package net.ryuya_dev.sleepstore

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.os.Parcel
import android.os.Process
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.PendingOldHooks
import dev.ryuya.xposedkit.ProcessGuards
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.HashSet
import kotlin.jvm.JvmStatic
import org.json.JSONObject

/* フレームワークの指定範囲内でのみ動作し、PM や MARs の状態を書き換えない。 */
class StoreHook : XposedModule() {
    private val pendingOldHooks = PendingOldHooks { error ->
        ModernHook.log("OLD_HOOK_UNHOOK_ERROR reason=$error")
    }
    private val hotReloadGate = HotReloadGate { error ->
        ModernHook.log("HOT_RELOAD_RETIRE_ERROR reason=$error")
    }
    private var remote: Any? = null
    private var rawState: Method? = null
    private var rawAuto: Method? = null
    private var process: String? = null
    private var hostPackage: String? = null
    private var hostLoader: ClassLoader? = null
    private var hostAppInfo: ApplicationInfo? = null
    private var activeGuard: StoreCrashGuard? = null
    private var diagnostic: Thread? = null
    @Volatile private var deoptSession: AutoDeoptSession? = null
    @Volatile private var packageListTypes: Set<String> = PACKAGE_LIST_TYPES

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
        if (diagnostic?.isAlive == true) return false
        return hotReloadGate.tryRetire {
            param.setSavedInstanceState(arrayOf<Any?>(pkg, loader, hostAppInfo))
        }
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
        // Application.attach は実行済みのため、各プロセスでコンテキストを取得し、メインプロセスだけで再診断する。
        val application = runCatching {
            ModernHook.findClass("android.app.AppGlobals", null)
                .getMethod("getInitialApplication")
                .invoke(null) as? Application
        }.onFailure { ModernHook.log("CHECK_ERROR package=$pkg reason=$it") }.getOrNull()
        val context = application ?: StoreCrashGuard.resolveCurrentContext()
        if (context != null) deoptSession?.scheduleCallGraph(context)
        if (process == pkg && application?.packageName == pkg) startDiagnostic(application)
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

    private fun installForPackage(
        pkg: String,
        loader: ClassLoader,
        appInfo: ApplicationInfo?,
        coldStart: Boolean,
    ): Boolean {
        // ホットリロードは onPackageReady を経由しないため、ここでも対象外のプロセスを弾く。
        if (ProcessGuards.isIsolatedProcess() || ProcessGuards.isSystemProcess(process)) return false
        if (pkg in EXCLUDED) return false
        if (pkg == BuildConfig.APPLICATION_ID) {
            if (!installFrameworkIndicator(loader)) return false
            hostPackage = pkg
            hostLoader = loader
            hostAppInfo = appInfo
            hotReloadGate.track()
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
            if (pmDex != null && pmDex.listWrapperClasses.isNotEmpty()) {
                packageListTypes = pmDex.listWrapperClasses
            }
            val globals = ModernHook.findClass(pmDex?.appGlobalsClass ?: "android.app.AppGlobals", null)
            remote = StoreHook.invoke(globals.getDeclaredMethod("getPackageManager"), null)
            rawState = stateRead("getApplicationEnabledSetting", Int::class.javaPrimitiveType!!)
            rawAuto = stateRead("isPackageAutoDisabled", Boolean::class.javaPrimitiveType!!)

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
                StoreCrashGuard.cancelScheduledHealthy()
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
                        // 次回起動に備え、終了理由を再判定するフックだけを巻き戻しの対象外にする。
                        hookApplicationAttach(candidateGuard, currentPid, runDiagnostic = false, tx = null)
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
            guard?.let { currentGuard ->
                tx.addCleanup {
                    StoreCrashGuard.cancelScheduledHealthy()
                    currentGuard.clearPending()
                }
            }
            deoptSession?.retire()
            val session = AutoDeoptSession(
                module = this,
                loader = loader,
                moduleInfo = runCatching { moduleApplicationInfo }.getOrNull(),
                moduleVersion = BuildConfig.VERSION_CODE,
                feature = "sleepstore_hooks",
                logTag = "SleepStore",
            )
            deoptSession = session
            val retireSession: () -> Unit = {
                session.retire()
                if (deoptSession === session) deoptSession = null
            }
            tx.addCleanup(retireSession)

            val hooked = HashSet<Method>()
            install(ModernHook.findClass(appPackageManagerClass, null), hooked, tx)
            install(requireNotNull(remote).javaClass, hooked, tx)
            installSessionStatePreservation(pkg, tx)
            if (coldStart) hookApplicationAttach(guard, currentPid, runDiagnostic = true, tx = tx)
            ModernHook.log("HOOK_READY package=$pkg process=$process methods=${hooked.size}")

            tx.commit()
            hostPackage = pkg
            hostLoader = loader
            hostAppInfo = appInfo
            activeGuard = guard
            hotReloadGate.track()
            hotReloadGate.addRetireAction(retireSession)
            hotReloadGate.addRetireAction {
                // 意図的な再読込をクラッシュとして誤計上しないよう、旧タイマーと起動記録を解除する。
                StoreCrashGuard.cancelScheduledHealthy()
                guard?.clearPending()
                if (activeGuard === guard) activeGuard = null
            }
            guard?.let { currentGuard ->
                // 起動 15 秒後にバックグラウンドで健全化を記録する。
                StoreCrashGuard.scheduleHealthy { currentGuard.healthy(currentPid) }
            }
            return true
        } catch (e: Throwable) {
            ModernHook.log("HOST_DISABLED package=$pkg reason=$e")
            return false
        } finally {
            tx.rollback()
        }
    }

    private fun hookApplicationAttach(
        guard: StoreCrashGuard?,
        currentPid: Int,
        runDiagnostic: Boolean,
        tx: HookTransaction?,
    ) {
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        attach.isAccessible = true
        val handle = ModernHook.hookMethod(
            attach,
            object : ModernHook.Callback() {
                override fun afterHookedMethod(param: ModernHook.Param) {
                    if (param.hasThrowable()) return
                    val context = param.args[0] as? Context ?: return
                    if (guard != null && guard.needsExitReconciliation()) {
                        guard.reconcileWithExitRecords(currentPid, StoreCrashGuard.collectExitRecords(context))
                    }
                    if (runDiagnostic) {
                        deoptSession?.scheduleCallGraph(context)
                        startDiagnostic(context)
                    }
                }
            },
            gate = if (tx != null) hotReloadGate else null,
        )
        tx?.addHook(handle)
        if (runDiagnostic) {
            deoptSession?.record(attach)
            deoptSession?.deoptimizeClassesSync(Application::class.java)
        }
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
            tx.addHook(
                ModernHook.hookMethod(
                    createSession,
                    object : ModernHook.Callback() {
                        override fun beforeHookedMethod(param: ModernHook.Param) {
                            val original = param.args[0] as? PackageInstaller.SessionParams ?: return
                            val target = packageName.get(original) as? String ?: return
                            if (target.isEmpty() || persistSetting.getBoolean(original)) return
                            val user = param.args[3] as? Int ?: return
                            if (!deep(target, user)) return

                            val session = copy.invoke(original) as PackageInstaller.SessionParams
                            session.setApplicationEnabledSettingPersistent()
                            param.args[0] = session
                            ModernHook.log("UPDATE_KEEP_DISABLED package=$target user=$user host=$hostPackage")
                        }
                    },
                    gate = hotReloadGate,
                ),
            )
            deoptSession?.record(createSession)
            deoptSession?.deoptimizeClassesSync(installer)
            ModernHook.log("SESSION_STATE_PRESERVATION_READY package=$hostPackage")
        } catch (error: Exception) {
            ModernHook.log("SESSION_STATE_PRESERVATION_UNAVAILABLE package=$hostPackage reason=$error")
        }
    }

    @Synchronized
    private fun startDiagnostic(context: Context) {
        if (hotReloadGate.isRetired || diagnostic?.isAlive == true) return
        diagnostic = Thread({ diagnose(context) }, "SleepStore-check").also { it.start() }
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
            val callback = when (name) {
                in READS -> object : ModernHook.Callback() {
                    override fun afterHookedMethod(param: ModernHook.Param) {
                        if (RAW.get() || param.hasThrowable()) return
                        try {
                            param.setResult(adapt(param.getResult()))
                        } catch (e: Throwable) {
                            ModernHook.log("READ_UNCHANGED method=$name reason=$e")
                        }
                    }
                }
                "setApplicationEnabledSetting" -> object : ModernHook.Callback() {
                    override fun beforeHookedMethod(param: ModernHook.Param) {
                        if (RAW.get() || param.args.size < 3) return
                        val target = param.args[0] as? String ?: return
                        val requested = param.args[1] as? Int ?: return
                        val user = if (param.args.size >= 5 && param.args[3] is Int) {
                            param.args[3] as Int
                        } else {
                            Process.myUid() / 100000
                        }
                        if ((requested == 0 || requested == 1) && deep(target, user)) {
                            param.setResult(null)
                            ModernHook.log("ENABLE_BLOCKED package=$target process=$process")
                        }
                    }
                }
                "getApplicationEnabledSetting", "isPackageAutoDisabled" -> object : ModernHook.Callback() {
                    override fun afterHookedMethod(param: ModernHook.Param) {
                        if (RAW.get() || param.hasThrowable()) return
                        val target = param.args.getOrNull(0) as? String ?: return
                        val user = param.args.getOrNull(1) as? Int ?: (Process.myUid() / 100000)
                        if (deep(target, user)) {
                            param.setResult(if (name == "isPackageAutoDisabled") false else 0)
                        }
                    }
                }
                else -> continue
            }
            if (!hooked.add(method)) continue
            method.isAccessible = true
            tx.addHook(ModernHook.hookMethod(method, callback, gate = hotReloadGate))
            deoptSession?.record(method)
        }
        deoptSession?.deoptimizeClassesSync(type)
    }

    private fun stateRead(name: String, result: Class<*>): Method =
        requireNotNull(remote).javaClass
            .getMethod(name, String::class.java, Int::class.javaPrimitiveType)
            .also { check(!Modifier.isStatic(it.modifiers) && it.returnType == result) }

    @Throws(Exception::class)
    private fun raw(method: Method, pkg: String?, user: Int): Any? {
        val previous = StoreHook.RAW.get()
        StoreHook.RAW.set(true)
        try {
            return StoreHook.invoke(method, remote, pkg, user)
        } finally {
            StoreHook.RAW.set(previous)
        }
    }

    private fun deep(pkg: String?, user: Int): Boolean {
        try {
            val state = raw(rawState!!, pkg, user) as Int
            return Eligibility.isDeepSleeping(
                state,
                state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED &&
                    raw(rawAuto!!, pkg, user) as Boolean,
            )
        } catch (ignored: Throwable) {
            return false
        }
    }

    private fun app(info: ApplicationInfo?): ApplicationInfo? {
        if (
            info == null ||
                (info.enabled && StoreHook.setting(info) != 4) ||
                !deep(info.packageName, info.uid / 100000)
        )
            return info
        val copy = ApplicationInfo(info)
        copy.enabled = true
        StoreHook.setIntField(copy, "enabledSetting", 0)
        return copy
    }

    @Throws(Throwable::class)
    private fun adapt(value: Any?): Any? {
        if (value is ApplicationInfo) return app(value as ApplicationInfo?)
        if (value is PackageInfo) {
            val old: PackageInfo? = value as PackageInfo?
            val ai = app(old!!.applicationInfo)
            if (ai === old!!.applicationInfo) return old
            val parcel = Parcel.obtain()
            try {
                old!!.writeToParcel(parcel, 0)
                parcel.setDataPosition(0)
                val copy = PackageInfo.CREATOR.createFromParcel(parcel)
                copy.applicationInfo = ai
                return copy
            } finally {
                parcel.recycle()
            }
        }
        if (value is MutableList<*>) {
            val copy = ArrayList<Any?>()
            var changed: Boolean = false
            for (item in value as MutableList<*>) {
                val next = adapt(item)
                copy.add(next)
                changed = changed or (next !== item)
            }
            return if (changed) copy else value
        }
        if (value != null && value.javaClass.name in packageListTypes) {
            // Android 17 では Binder 境界で型付きの PackageInfoList サブクラスも使われる。
            val type = value.javaClass
            val getList = type.getMethod("getList")
            if (Modifier.isStatic(getList.modifiers) || getList.returnType != List::class.java) return value
            val list = StoreHook.invoke(getList, value)
            val next = adapt(list)
            if (next !== list) {
                val constructor = type.getDeclaredConstructor(List::class.java)
                constructor.isAccessible = true
                return constructor.newInstance(next)
            }
        }
        return value
    }

    /* ストアと同じ PackageManager API で読み取り専用の確認を行う。 */
    private fun diagnose(context: Context) {
        try {
            var deepCount: Int = 0
            var preserved: Int = 0
            var failed: Int = 0
            val previous = StoreHook.RAW.get()
            StoreHook.RAW.set(true)
            var original: MutableList<ApplicationInfo?>?
            try {
                original = context.getPackageManager().getInstalledApplications(0)
            } finally {
                StoreHook.RAW.set(previous)
            }
            for (ai in original) {
                val user: Int = ai!!.uid / 100000
                val state: Int = raw(rawState!!, ai!!.packageName, user) as Int
                val auto = state == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED &&
                    raw(rawAuto!!, ai!!.packageName, user) as Boolean
                val visible =
                    context.getPackageManager().getApplicationEnabledSetting(ai!!.packageName)
                val read = context.getPackageManager().getApplicationInfo(ai!!.packageName, 0)
                if (Eligibility.isDeepSleeping(state, auto)) {
                    deepCount++
                    if (visible != 0 || !read.enabled) failed++
                } else if (state == 2 || state == 3 || state == 4) {
                    preserved++
                    if (visible != state || read.enabled != ai!!.enabled) failed++
                }
            }
            val result =
                JSONObject()
                    .put("process", process)
                    .put("deepSleepingVisible", deepCount)
                    .put("disabledPreserved", preserved)
                    .put("failures", failed)
                    .put("api", ModernHook.apiVersion())
                    .put("time", System.currentTimeMillis())
            context.openFileOutput("sleepstore-diagnostics.json", Context.MODE_PRIVATE).use { out ->
                out.write(result.toString(2).toByteArray(StandardCharsets.UTF_8))
            }
            ModernHook.log("CHECK " + result)
        } catch (e: Throwable) {
            ModernHook.log("CHECK_ERROR " + e)
        }
    }

    companion object {
        private val PACKAGE_LIST_TYPES = setOf(
            "android.content.pm.ParceledListSlice",
            "android.content.pm.PackageInfoList",
        )
        private val RAW: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }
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

        @JvmStatic
        private fun setting(info: ApplicationInfo): Int {
            try {
                return StoreHook.getField(info.javaClass, "enabledSetting")!!.getInt(info)
            } catch (ignored: Throwable) {
                return -1
            }
        }

        @JvmStatic
        @Throws(Exception::class)
        private fun invoke(method: Method, receiver: Any?, vararg args: Any?): Any? {
            method.setAccessible(true)
            try {
                return method.invoke(receiver, *args)
            } catch (e: InvocationTargetException) {
                val cause = e.cause
                if (cause is Exception) throw cause as Exception
                if (cause is Error) throw cause as Error
                throw e
            }
        }

        @JvmStatic
        @Throws(NoSuchFieldException::class)
        private fun getField(owner: Class<*>, name: String?): Field? {
            var type: Class<*>? = owner
            while (type != null) {
                try {
                    val field = type.getDeclaredField(name)
                    field.setAccessible(true)
                    return field
                } catch (ignored: NoSuchFieldException) {}
                type = type.getSuperclass()
            }
            throw NoSuchFieldException(owner.getName() + "." + name)
        }

        @JvmStatic
        private fun setIntField(receiver: Any, name: String?, value: Int) {
            try {
                StoreHook.getField(receiver.javaClass, name)!!.setInt(receiver, value)
            } catch (e: ReflectiveOperationException) {
                throw IllegalStateException(e)
            }
        }
    }
}
