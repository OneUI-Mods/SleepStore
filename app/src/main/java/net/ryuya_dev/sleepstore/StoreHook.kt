package net.ryuya_dev.sleepstore

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Parcel
import android.os.Process
import android.util.AtomicFile
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import dev.ryuya.xposedkit.ProcessGuards
import dev.ryuya.xposedkit.UnlockGate
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.net.URLEncoder
import java.util.ArrayList
import java.util.HashSet
import org.json.JSONObject

/* フレームワークの指定範囲内でのみ動作し、PM や MARs の状態を書き換えない。 */
class StoreHook : XposedModule() {
    private val pendingOldHooks = PendingOldHooks { error ->
        ModernHook.log("OLD_HOOK_UNHOOK_ERROR reason=$error")
    }
    private val hotReloadGate = HotReloadGate { error ->
        ModernHook.log("HOT_RELOAD_RETIRE_ERROR reason=$error")
    }
    private lateinit var remote: Any
    private lateinit var rawState: Method
    private lateinit var rawAuto: Method

    // 初期化に失敗した場合も同じ世代では再探索しない。
    private val stateMethods by lazy {
        runCatching {
            val state = stateRead("getApplicationEnabledSetting", Int::class.javaPrimitiveType!!)
            val auto = stateRead("isPackageAutoDisabled", Boolean::class.javaPrimitiveType!!)
            state to auto
        }
    }
    private val enabledSetting = runCatching {
        ApplicationInfo::class.java.getDeclaredField("enabledSetting").apply { isAccessible = true }
    }.getOrNull()

    private data class ListAccess(val getList: Method, val constructor: Constructor<*>)
    private var listAccess: Map<Class<*>, ListAccess> = emptyMap()
    private val reads = ReadScope()
    private var process: String? = null
    private var hostPackage: String? = null
    private var hostLoader: ClassLoader? = null
    private var hostAppInfo: ApplicationInfo? = null
    private var provisionalAttach: XposedInterface.HookHandle? = null
    @Volatile private var diagnostic: Thread? = null
    @Volatile private var deoptSession: AutoDeoptSession? = null
    private var needsDiagnostic = false

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        ModernHook.attach(this)
        process = param.getProcessName()
        ModernHook.log(
            ("MODULE_LOADED api=" +
                ModernHook.apiVersion() +
                " framework=" +
                ModernHook.frameworkDescription() +
                " process=" +
                process)
        )
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!isEligibleStoreProcess(param.packageName, process, param.isFirstPackage)) return
        installForPackage(
            param.packageName,
            param.classLoader,
            param.applicationInfo,
            coldStart = true,
        )
    }

    @Synchronized
    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val pkg = hostPackage ?: return false
        val loader = hostLoader ?: return false
        // 停止に時間がかかる場合は、通常フックを稼働させたまま次回の要求を待つ。
        if (!stopDiagnostic()) return false
        val session = deoptSession
        if (session != null && session.isWorkerRunning && !session.awaitRetire()) return false
        // 必須の終了確認に失敗した後の再要求でも、新しい引数に引き継ぎ情報を保存する。
        val state = arrayOf<Any?>(pkg, loader, hostAppInfo)
        if (hotReloadGate.isRetired) param.setSavedInstanceState(state)
        return hotReloadGate.tryRetire { param.setSavedInstanceState(state) }
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        val pkg = runHotReloadTransition(
            oldHandles = param.oldHookHandles,
            attachModule = { onModuleLoaded(param) },
            readSavedInstanceState = { param.savedInstanceState },
            install = { name, loader, appInfo -> installForPackage(name, loader, appInfo, coldStart = false) },
        ) ?: return
        ModernHook.log("ONEUI_MODS_HOT_RELOAD package=${BuildConfig.APPLICATION_ID} version=${BuildConfig.VERSION_CODE} pid=${Process.myPid()}")
        if (pkg == BuildConfig.APPLICATION_ID) return
        // 更新時は既に接続済みのホストからコンテキストを取得する。
        StoreCrashGuard.resolveCurrentContext()?.let { scheduleHostWork(it) }
    }

    /** 保存状態の取得から新世代の登録までを保護し、診断に進む前に必ず旧フックを解放する。 */
    internal fun runHotReloadTransition(
        oldHandles: Collection<XposedInterface.HookHandle>,
        attachModule: () -> Unit,
        readSavedInstanceState: () -> Any?,
        install: (String, ClassLoader, ApplicationInfo?) -> Boolean,
    ): String? {
        pendingOldHooks.track(oldHandles)
        return pendingOldHooks.unhookAfter {
            attachModule()
            val state = readSavedInstanceState() as? Array<*> ?: return@unhookAfter null
            if (state.size < 3) return@unhookAfter null
            val pkg = state[0] as? String ?: return@unhookAfter null
            val loader = state[1] as? ClassLoader ?: return@unhookAfter null
            val appInfo = state[2]
            if (appInfo !is ApplicationInfo?) return@unhookAfter null
            if (install(pkg, loader, appInfo)) pkg else null
        }
    }

    @Synchronized
    private fun installForPackage(
        pkg: String,
        loader: ClassLoader,
        appInfo: ApplicationInfo?,
        coldStart: Boolean,
    ): Boolean {
        // ホットリロードは onPackageReady を経由しないため、ここでも対象外のプロセスを弾く。
        if (ProcessGuards.isIsolatedProcess() || ProcessGuards.isSystemProcess(process)) return false
        if (pkg in EXCLUDED || hostPackage != null) return false
        hotReloadGate.track()
        if (pkg == BuildConfig.APPLICATION_ID) {
            if (!installFrameworkIndicator(loader)) return false
            hostPackage = pkg
            hostLoader = loader
            hostAppInfo = appInfo
            return true
        }
        // メーカー名縛りは撤廃し、SDK 条件とフレームワーク契約（isPackageAutoDisabled 等）の一致で判定する。
        if (!Eligibility.isSdkSupported(Build.VERSION.SDK_INT)) {
            ModernHook.log("UNSUPPORTED package=$pkg sdk=${Build.VERSION.SDK_INT}")
            return false
        }
        val currentPid = Process.myPid()
        val appPackageManagerClass: String
        val guard: StoreCrashGuard?
        try {
            DexFeatureCache.configureRemote(
                runCatching { getRemotePreferences(DexFeatureCache.REMOTE_GROUP) }.getOrNull(),
            )
            val pmDex = SleepStoreDexResolvers.resolvePmVisibility()
            appPackageManagerClass = pmDex?.appPackageManagerClass ?: "android.app.ApplicationPackageManager"
            val wrappers = pmDex?.listWrapperClasses?.takeIf { it.isNotEmpty() } ?: PACKAGE_LIST_TYPES
            listAccess = resolveListAccess(wrappers)
            val globals = ModernHook.findClass(pmDex?.appGlobalsClass ?: "android.app.AppGlobals", null)
            remote = requireNotNull(globals.getDeclaredMethod("getPackageManager").apply {
                isAccessible = true
            }.invoke(null))
            val methods = stateMethods.getOrThrow()
            rawState = methods.first
            rawAuto = methods.second

            // 対象契約の一致確認後にストアアプリ向け CrashGuard を検査し、連続クラッシュ時はフックを抑止する。
            guard = StoreCrashGuard.guardDirectoryFor(appInfo)?.let { guardDir ->
                val guardRemote = runCatching {
                    getRemotePreferences(StoreCrashGuard.REMOTE_GROUP)
                }.getOrNull()
                val resetEpoch = StoreCrashGuard.readRemoteResetEpoch(guardRemote)
                val storeVersion = StoreCrashGuard.resolveStoreVersion(appInfo)
                val candidateGuard = StoreCrashGuard(
                    guardDir = guardDir,
                    processName = process ?: pkg,
                    storeVersion = storeVersion,
                )
                val collectedExits = StoreCrashGuard.collectExitRecordsForPackage(pkg)
                val allowed = candidateGuard.beginAttempt(
                    remoteResetEpoch = resetEpoch,
                    currentPid = currentPid,
                    exits = collectedExits.orEmpty(),
                    exitsAvailable = collectedExits != null,
                )
                if (!allowed) {
                    ModernHook.log("CRASH_GUARD_BLOCKED package=$pkg process=$process resetEpoch=$resetEpoch")
                    if (coldStart && candidateGuard.hasProvisionalBlock()) {
                        // 通常フックを登録しない場合も、一時フックを世代交代の管理下に置く。
                        hookApplicationAttach(candidateGuard, currentPid, tx = null)
                        hostPackage = pkg
                        hostLoader = loader
                        hostAppInfo = appInfo
                    }
                    return false
                }
                candidateGuard
            }
        } catch (e: Throwable) {
            ModernHook.log("HOST_DISABLED package=$pkg reason=$e")
            return false
        }

        val tx = HookTransaction { error ->
            ModernHook.log("HOOK_ROLLBACK_ERROR package=$pkg reason=$error")
        }
        try {
            if (guard != null) tx.addCleanup { guard.retire() }
            needsDiagnostic = process == pkg && guard?.needsDiagnostic == true
            val session = AutoDeoptSession(
                module = this,
                loader = loader,
                moduleInfo = runCatching { moduleApplicationInfo }.getOrNull(),
                moduleVersion = BuildConfig.VERSION_CODE,
                feature = "sleepstore_hooks",
                logTag = "SleepStore",
            )
            deoptSession = session
            tx.addCleanup {
                if (!session.awaitRetire()) ModernHook.log("DEOPT_RETIRE_TIMEOUT package=$pkg")
                deoptSession = null
            }

            val hooked = HashSet<Method>()
            install(ModernHook.findClass(appPackageManagerClass, null), hooked, tx)
            install(remote.javaClass, hooked, tx)
            installSessionStatePreservation(pkg, tx)
            if (coldStart) hookApplicationAttach(guard, currentPid, tx)
            ModernHook.log("HOOK_READY package=$pkg process=$process methods=${hooked.size}")

            guard?.scheduleHealthy(currentPid)
            hotReloadGate.addRequiredRetireAction(session.asRetireHandle())
            if (guard != null) hotReloadGate.addRequiredRetireAction { guard.retire() }
            tx.commit()
            hostPackage = pkg
            hostLoader = loader
            hostAppInfo = appInfo
            return true
        } catch (e: Throwable) {
            ModernHook.log("HOST_DISABLED package=$pkg reason=$e")
            return false
        } finally {
            tx.rollback()
        }
    }

    @Synchronized
    private fun releaseProvisionalAttach(): Boolean {
        val handle = provisionalAttach ?: return true
        return runCatching {
            handle.unhook()
            provisionalAttach = null
            true
        }.onFailure { ModernHook.log("ATTACH_UNHOOK_ERROR reason=$it") }.getOrDefault(false)
    }

    private fun hookApplicationAttach(
        guard: StoreCrashGuard?,
        currentPid: Int,
        tx: HookTransaction?,
    ) {
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        attach.isAccessible = true
        val provisional = tx == null
        val handle = ModernHook.hookMethod(attach, hotReloadGate) { chain ->
            try {
                ModernHook.read(chain) { result ->
                    val context = chain.args[0] as? Context ?: return@read result
                    if (guard != null && guard.needsExitReconciliation()) {
                        guard.reconcileWithExitRecords(currentPid, StoreCrashGuard.collectExitRecords(context))
                    }
                    if (!provisional) scheduleHostWork(context)
                    result
                }
            } finally {
                if (provisional) releaseProvisionalAttach()
            }
        }
        if (tx == null) {
            provisionalAttach = handle
            hotReloadGate.addRequiredRetireAction { releaseProvisionalAttach() }
        } else {
            tx.addHook(handle)
            deoptSession?.record(attach)
            deoptSession?.deoptimizeClassesSync(Application::class.java)
        }
    }

    private fun scheduleHostWork(context: Context) {
        runCatching {
            val deviceContext = context.createDeviceProtectedStorageContext()
            // 解析側でアプリのコンテキストを取り直すため、初回ロック解除まで開始しない。
            val unlock = UnlockGate.whenUnlocked(deviceContext) {
                hotReloadGate.runOrBypass({}) {
                    deoptSession?.scheduleCallGraph(deviceContext)
                    if (needsDiagnostic) startDiagnostic(deviceContext)
                }
            }
            hotReloadGate.addRequiredRetireAction(unlock)
        }.onFailure { ModernHook.log("HOST_WORK_ERROR reason=$it") }
    }

    private fun installSessionStatePreservation(hostPackage: String, tx: HookTransaction) {
        try {
            val dex = SleepStoreDexResolvers.resolveSessionPreservation()
            val installer = ModernHook.findClass(
                dex?.installerProxyClass ?: "android.content.pm.IPackageInstaller\$Stub\$Proxy",
                null,
            )
            val params = PackageInstaller.SessionParams::class.java
            val packageName = params.getField("appPackageName")
            val persistSetting = params.getField("applicationEnabledSettingPersistent")
            val copy = params.getMethod("copy")
            val createSession = installer.getDeclaredMethod(
                "createSession",
                params,
                String::class.java,
                String::class.java,
                Int::class.javaPrimitiveType,
            )
            createSession.isAccessible = true
            tx.addHook(ModernHook.hookMethod(createSession, hotReloadGate) { chain ->
                val args = chain.args
                val original = args[0] as? PackageInstaller.SessionParams ?: return@hookMethod chain.proceed()
                val target = packageName.get(original) as? String ?: return@hookMethod chain.proceed()
                val user = args[3] as? Int ?: return@hookMethod chain.proceed()
                if (target.isEmpty() || persistSetting.getBoolean(original) || !deep(target, user)) {
                    return@hookMethod chain.proceed()
                }
                val session = copy.invoke(original) as PackageInstaller.SessionParams
                session.setApplicationEnabledSettingPersistent()
                ModernHook.log("UPDATE_KEEP_DISABLED package=$target user=$user host=$hostPackage")
                ModernHook.replaceSession(chain, session)
            })
            deoptSession?.record(createSession)
            deoptSession?.deoptimizeClassesSync(installer)
            ModernHook.log("SESSION_STATE_PRESERVATION_READY package=$hostPackage")
        } catch (error: Exception) {
            ModernHook.log("SESSION_STATE_PRESERVATION_UNAVAILABLE package=$hostPackage reason=$error")
        }
    }

    @Synchronized
    private fun startDiagnostic(context: Context) {
        if (hotReloadGate.isRetired || diagnostic != null) return
        val worker = Thread({ diagnose(context) }, "SleepStore-check")
        diagnostic = worker
        hotReloadGate.addRequiredRetireAction { stopDiagnostic() }
        worker.start()
    }

    private fun stopDiagnostic(): Boolean {
        val worker = diagnostic ?: return true
        if (!worker.isAlive) return true
        if (worker === Thread.currentThread()) return false
        worker.interrupt()
        return try {
            worker.join(500L)
            !worker.isAlive
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    private fun installFrameworkIndicator(loader: ClassLoader?): Boolean {
        return try {
            // Vector はモジュールのコードと設定アプリのクラスを別々に読み込む。
            val activity = ModernHook.findClass(MainActivity::class.java.name, loader)
            activity.getField("frameworkInjected").setBoolean(null, true)
            ModernHook.log("UI_INDICATOR_READY")
            true
        } catch (e: Throwable) {
            ModernHook.log("UI_INDICATOR_DISABLED " + e)
            false
        }
    }

    private fun install(type: Class<*>, hooked: MutableSet<Method>, tx: HookTransaction) {
        for (method in type.declaredMethods) {
            val name = method.name
            val operation = when (name) {
                in READS -> Operation.INFO
                "getApplicationEnabledSetting" -> Operation.STATE
                "isPackageAutoDisabled" -> Operation.AUTO
                "setApplicationEnabledSetting" -> Operation.SET
                else -> continue
            }
            if (!hooked.add(method)) continue
            method.isAccessible = true
            tx.addHook(ModernHook.hookMethod(method, hotReloadGate) { chain ->
                reads.intercept(operation, chain) {
                    when (operation) {
                        Operation.INFO -> ModernHook.read(chain) { original ->
                            try {
                                adapt(original)
                            } catch (error: Throwable) {
                                ModernHook.log("READ_UNCHANGED method=$name reason=$error")
                                original
                            }
                        }
                        Operation.SET -> preventEnable(chain)
                        Operation.STATE, Operation.AUTO -> ModernHook.read(chain) { original ->
                            adjustSignal(operation, chain.args, original)
                        }
                        Operation.RAW -> chain.proceed()
                    }
                }
            })
            deoptSession?.record(method)
        }
        deoptSession?.deoptimizeClassesSync(type)
    }

    internal enum class Operation { INFO, STATE, AUTO, SET, RAW }

    /** 同一スレッドの外側の呼び出しだけで変換する。直接の Binder 呼び出しはそれ自体を外側とする。 */
    internal class ReadScope {
        private val operation = ThreadLocal<Operation>()
        private val arguments = ThreadLocal<List<*>>()

        private fun sameRequest(kind: Operation, outer: List<*>, inner: List<*>): Boolean {
            if (outer.firstOrNull() != inner.firstOrNull()) return false
            if (kind == Operation.SET && outer.getOrNull(1) != inner.getOrNull(1)) return false
            val userIndex = if (kind == Operation.SET) 3 else 1
            val outerUser = outer.getOrNull(userIndex) as? Int
            val innerUser = inner.getOrNull(userIndex) as? Int
            if (outerUser == innerUser) return true
            if (outerUser != null && innerUser != null) return false
            val currentUser = Process.myUid() / 100000
            return (outerUser ?: currentUser) == (innerUser ?: currentUser)
        }

        inline fun intercept(kind: Operation, chain: XposedInterface.Chain, transform: () -> Any?): Any? {
            val previous = operation.get()
            if (previous == Operation.RAW) return chain.proceed()
            val outer = arguments.get()
            val inner = if (kind == Operation.INFO) null else chain.args
            if (kind == previous && (inner == null || outer != null && sameRequest(kind, outer, inner))) {
                return chain.proceed()
            }
            operation.set(kind)
            arguments.set(inner)
            try {
                return transform()
            } finally {
                arguments.set(outer)
                operation.set(previous)
            }
        }

        inline fun <T> raw(action: () -> T): T {
            val previous = operation.get()
            operation.set(Operation.RAW)
            try {
                return action()
            } finally {
                operation.set(previous)
            }
        }
    }

    private fun preventEnable(chain: XposedInterface.Chain): Any? {
        val args = chain.args
        val target = args.getOrNull(0) as? String ?: return chain.proceed()
        val requested = args.getOrNull(1) as? Int ?: return chain.proceed()
        if (args.size < 3 || (requested != 0 && requested != 1)) return chain.proceed()
        val user = (if (args.size >= 5) args[3] as? Int else null) ?: (Process.myUid() / 100000)
        if (!deep(target, user)) return chain.proceed()
        ModernHook.log("ENABLE_BLOCKED package=$target process=$process")
        return null
    }

    private fun adjustSignal(kind: Operation, args: List<*>, original: Any?): Any? {
        val target = args.firstOrNull() as? String ?: return original
        fun userId() = args.getOrNull(1) as? Int ?: (Process.myUid() / 100000)
        return try {
            if (kind == Operation.STATE) {
                visibleState(original as? Int ?: return original) {
                    reads.raw { rawAuto.invoke(remote, target, userId()) == true }
                }
            } else if (original == true) {
                reads.raw { rawState.invoke(remote, target, userId()) != DISABLED_UNTIL_USED }
            } else {
                original
            }
        } catch (_: Throwable) {
            original
        }
    }

    private fun stateRead(name: String, result: Class<*>): Method =
        remote.javaClass.getMethod(name, String::class.java, Int::class.javaPrimitiveType).apply {
            check(!Modifier.isStatic(modifiers) && returnType == result)
            isAccessible = true
        }

    /** 一覧の型は初期化時だけ解決し、失敗した型は以降も変換しない。 */
    private fun resolveListAccess(names: Set<String>): Map<Class<*>, ListAccess> = buildMap {
        for (name in names) {
            runCatching {
                val type = ModernHook.findClass(name, null)
                val getList = type.getMethod("getList").apply {
                    check(!Modifier.isStatic(modifiers) && returnType == List::class.java)
                    isAccessible = true
                }
                val constructor = type.getDeclaredConstructor(List::class.java).apply { isAccessible = true }
                put(type, ListAccess(getList, constructor))
            }.onFailure { ModernHook.log("LIST_WRAPPER_UNAVAILABLE type=$name") }
        }
    }

    private fun deep(pkg: String, user: Int): Boolean = try {
        reads.raw {
            rawState.invoke(remote, pkg, user) == DISABLED_UNTIL_USED &&
                rawAuto.invoke(remote, pkg, user) == true
        }
    } catch (_: Throwable) {
        false
    }

    private fun app(info: ApplicationInfo): ApplicationInfo {
        val setting = enabledSetting ?: return info
        if (info.enabled && setting.getInt(info) != DISABLED_UNTIL_USED) return info
        if (!deep(info.packageName, info.uid / 100000)) return info
        return ApplicationInfo(info).apply {
            enabled = true
            setting.setInt(this, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
        }
    }

    private fun adapt(value: Any?): Any? {
        if (value == null) return null
        if (value is ApplicationInfo) return app(value)
        if (value is PackageInfo) {
            val original = value.applicationInfo ?: return value
            val adjusted = app(original)
            if (adjusted === original) return value
            val parcel = Parcel.obtain()
            try {
                value.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                val copy = PackageInfo.CREATOR.createFromParcel(parcel)
                syncApplicationInfo(copy, adjusted)
                return copy
            } finally {
                parcel.recycle()
            }
        }
        if (value is List<*>) return mapChanged(value) { adapt(it) }
        val access = listAccess[value.javaClass] ?: return value
        val list = access.getList.invoke(value) as? List<*> ?: return value
        val next = mapChanged(list) { adapt(it) }
        return if (next === list) value else access.constructor.newInstance(next)
    }

    /** メインプロセスで初回とモジュール版更新時だけ、無効状態のアプリを照合する。 */
    private fun diagnose(context: Context) {
        try {
            val manager = context.packageManager
            var deepCount = 0
            var preserved = 0
            var failed = 0
            val original = reads.raw { manager.getInstalledApplications(0) }
            for (info in original) {
                if (Thread.currentThread().isInterrupted) return
                val user = info.uid / 100000
                val name = info.packageName
                val state = reads.raw { rawState.invoke(remote, name, user) as Int }
                if (state !in 2..DISABLED_UNTIL_USED) continue
                val auto = state == DISABLED_UNTIL_USED && reads.raw { rawAuto.invoke(remote, name, user) == true }
                val visible = manager.getApplicationEnabledSetting(name)
                val read = manager.getApplicationInfo(name, 0)
                if (Eligibility.isDeepSleeping(state, auto)) {
                    deepCount++
                    if (visible != 0 || !read.enabled) failed++
                } else {
                    preserved++
                    if (visible != state || read.enabled != info.enabled) failed++
                }
            }
            if (Thread.currentThread().isInterrupted) return
            val result = JSONObject()
                .put("process", process)
                .put("version", BuildConfig.VERSION_CODE)
                .put("deepSleepingVisible", deepCount)
                .put("disabledPreserved", preserved)
                .put("failures", failed)
                .put("api", ModernHook.apiVersion())
                .put("time", System.currentTimeMillis())
            val file = AtomicFile(File(context.filesDir, diagnosticFileName(process ?: context.packageName)))
            val output = file.startWrite()
            try {
                output.write(result.toString(2).toByteArray(Charsets.UTF_8))
                file.finishWrite(output)
            } catch (error: Throwable) {
                file.failWrite(output)
                throw error
            }
            ModernHook.log("CHECK $result")
        } catch (error: Throwable) {
            ModernHook.log("CHECK_ERROR $error")
        }
    }

    companion object {
        private val PACKAGE_LIST_TYPES = setOf(
            "android.content.pm.ParceledListSlice",
            "android.content.pm.PackageInfoList",
        )
        private const val DISABLED_UNTIL_USED = PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED
        private val READS = setOf(
            "getInstalledPackages",
            "getInstalledPackagesAsUser",
            "getInstalledApplications",
            "getInstalledApplicationsAsUser",
            "getPackageInfo",
            "getPackageInfoAsUser",
            "getApplicationInfo",
            "getApplicationInfoAsUser",
        )
        private val EXCLUDED = setOf(
            "android",
            "com.android.systemui",
            "com.samsung.android.lool",
            "com.samsung.android.sm",
            "com.samsung.android.sm_cn",
        )

        internal fun isEligibleStoreProcess(
            packageName: String,
            processName: String?,
            isFirstPackage: Boolean,
            isIsolated: Boolean = ProcessGuards.isIsolatedProcess(),
        ): Boolean = ProcessGuards.isEligibleAppProcess(
            packageName = packageName,
            processName = processName,
            isFirstPackage = isFirstPackage,
            requireMainProcess = false,
            isolated = isIsolated,
        ) && packageName !in EXCLUDED

        internal fun diagnosticFileName(process: String): String =
            "sleepstore-diagnostics-${URLEncoder.encode(process, "UTF-8")}.json"

        internal inline fun visibleState(state: Int, autoDisabled: () -> Boolean): Int =
            if (state == DISABLED_UNTIL_USED && autoDisabled()) PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
            else state

        /** 複製済みの同一パッケージの参照だけを統一し、各部品独自の有効状態には触れない。 */
        internal fun syncApplicationInfo(copy: PackageInfo, adjusted: ApplicationInfo) {
            copy.applicationInfo = adjusted
            fun update(components: Array<out ComponentInfo?>?) {
                components?.forEach { component ->
                    if (component != null && component.packageName == copy.packageName) {
                        component.applicationInfo = adjusted
                    }
                }
            }
            update(copy.activities)
            update(copy.services)
            update(copy.receivers)
            update(copy.providers)
        }

        /** 最初の変更までは元の一覧を共有し、変更時だけ処理済みの要素を転記する。 */
        internal inline fun mapChanged(value: List<*>, transform: (Any?) -> Any?): List<*> {
            var copy: ArrayList<Any?>? = null
            for ((index, item) in value.withIndex()) {
                val next = transform(item)
                if (copy == null && next !== item) {
                    copy = ArrayList(value.size)
                    for (previous in 0 until index) copy.add(value[previous])
                }
                copy?.add(next)
            }
            return copy ?: value
        }
    }
}
