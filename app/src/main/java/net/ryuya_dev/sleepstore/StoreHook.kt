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
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import java.lang.Boolean as JavaBoolean
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.nio.charset.StandardCharsets
import java.util.ArrayList
import java.util.HashSet
import kotlin.jvm.JvmStatic
import kotlin.math.log
import org.json.JSONObject

/* フレームワークの指定範囲内でのみ動作し、PM や MARs の状態を書き換えない。 */
class StoreHook : XposedModule() {
    private val hooks: MutableList<ModernHook.Handle?> = ArrayList<ModernHook.Handle?>()
    private val hooked: MutableSet<Method?> = HashSet<Method?>()
    private var remote: Any? = null
    private var rawState: Method? = null
    private var rawAuto: Method? = null
    private var process: String? = null
    private var hostPackage: String? = null
    private var hostLoader: ClassLoader? = null
    private var hostAppInfo: ApplicationInfo? = null
    private var activeGuard: StoreCrashGuard? = null
    private var diagnostic: Thread? = null
    private var retiring = false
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
        if (!param.isFirstPackage()) return
        installForPackage(
            param.getPackageName(),
            param.getClassLoader(),
            param.getApplicationInfo(),
            coldStart = true,
        )
    }

    @Synchronized
    override fun onHotReloading(param: HotReloadingParam): Boolean {
        val pkg = hostPackage ?: return false
        val loader = hostLoader ?: return false
        if (diagnostic?.isAlive == true) return false
        deoptSession?.retire()
        deoptSession = null
        // ホットリロード前に旧タイマーを解除し、意図的な再読込がクラッシュとして誤計上されないようにする。
        StoreCrashGuard.cancelScheduledHealthy()
        activeGuard?.clearPending()
        param.setSavedInstanceState(arrayOf<Any?>(pkg, loader, hostAppInfo))
        retiring = true
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        onModuleLoaded(param)
        val state = param.savedInstanceState as? Array<*> ?: return
        val pkg = state.getOrNull(0) as? String ?: return
        val loader = state.getOrNull(1) as? ClassLoader ?: return
        val appInfo = state.getOrNull(2) as? ApplicationInfo
        if (!installForPackage(pkg, loader, appInfo, coldStart = false)) return
        param.oldHookHandles.forEach { it.unhook() }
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

    private fun installForPackage(
        pkg: String,
        loader: ClassLoader,
        appInfo: ApplicationInfo?,
        coldStart: Boolean,
    ): Boolean {
        if (BuildConfig.APPLICATION_ID.equals(pkg)) {
            if (!installFrameworkIndicator(loader)) return false
            hostPackage = pkg
            hostLoader = loader
            hostAppInfo = appInfo
            return true
        }
        // Vector / LSPosed のスコープ設定を許可リストとし、システム側のポリシー保持プロセスは対象外にする。
        if (StoreHook.EXCLUDED!!.contains(pkg) || "system_server" == process) return false
        // メーカー名縛りは撤廃し、SDK 条件とフレームワーク契約（isPackageAutoDisabled 等）の一致で判定する。
        if (!Eligibility.isSdkSupported(Build.VERSION.SDK_INT)) {
            ModernHook.log("UNSUPPORTED package=$pkg sdk=${Build.VERSION.SDK_INT}")
            return false
        }
        val currentPid = Process.myPid()
        var guard: StoreCrashGuard? = null
        try {
            DexFeatureCache.configureRemote(
                runCatching { getRemotePreferences(DexFeatureCache.REMOTE_GROUP) }.getOrNull(),
            )
            val pmDex = SleepStoreDexResolvers.resolvePmVisibility()
            if (pmDex != null && pmDex.listWrapperClasses.isNotEmpty()) {
                packageListTypes = pmDex.listWrapperClasses
            }
            val globals = ModernHook.findClass(pmDex?.appGlobalsClass ?: "android.app.AppGlobals", null)
            remote = StoreHook.invoke(globals!!.getDeclaredMethod("getPackageManager"), null)
            rawState = stateRead("getApplicationEnabledSetting", Int::class.javaPrimitiveType!!)
            rawAuto = stateRead("isPackageAutoDisabled", Boolean::class.javaPrimitiveType!!)

            // 対象契約の一致確認後にストアアプリ向け CrashGuard を検査し、連続クラッシュ時はフックを抑止する。
            val guardDir = StoreCrashGuard.guardDirectoryFor(appInfo)
            if (guardDir != null) {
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
                        // 暫定ブロック時は終了理由の再判定だけを行い、ストア用フックは次回起動まで保留する。
                        hookApplicationAttach(candidateGuard, currentPid, runDiagnostic = false)
                    }
                    return false
                }
                guard = candidateGuard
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
            install(ModernHook.findClass(pmDex?.appPackageManagerClass ?: "android.app.ApplicationPackageManager", null))
            install(remote!!.javaClass)
            installSessionStatePreservation(pkg)
            ModernHook.log(
                "HOOK_READY package=" + pkg + " process=" + process + " methods=" + hooked.size
            )
            if (coldStart) hookApplicationAttach(guard, currentPid, runDiagnostic = true)
            hostPackage = pkg
            hostLoader = loader
            hostAppInfo = appInfo
            activeGuard = guard
            guard?.let { currentGuard ->
                // 起動 15 秒後にバックグラウンドで健全化を記録する。
                StoreCrashGuard.scheduleHealthy { currentGuard.healthy(currentPid) }
            }
            return true
        } catch (e: Throwable) {
            // 契約不一致またはアクセス不可の場合はフックを完全に巻き戻してホストを無傷に保つ。
            ModernHook.log("HOST_DISABLED package=" + pkg + " reason=" + e)
            unhookAll()
            StoreCrashGuard.cancelScheduledHealthy()
            guard?.clearPending()
            return false
        }
    }

    private fun hookApplicationAttach(guard: StoreCrashGuard?, currentPid: Int, runDiagnostic: Boolean) {
        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        attach.isAccessible = true
        hooks.add(
            ModernHook.hookMethod(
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
            ),
        )
        if (runDiagnostic) {
            deoptSession?.record(attach)
            deoptSession?.deoptimizeClassesSync(Application::class.java)
        }
    }

    private fun installSessionStatePreservation(hostPackage: String) {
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
            hooks.add(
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
        if (retiring || diagnostic?.isAlive == true) return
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

    private fun install(type: Class<*>) {
        for (method in type.getDeclaredMethods()) {
            val name = method.getName()
            if (
                !StoreHook.READS!!.contains(name) &&
                    (name != "setApplicationEnabledSetting") &&
                    (name != "getApplicationEnabledSetting") &&
                    (name != "isPackageAutoDisabled")
            )
                continue
            if (!hooked.add(method)) continue
            method.setAccessible(true)
            if (StoreHook.READS!!.contains(name)) {
                hooks.add(
                    ModernHook.hookMethod(
                        method,
                        object : ModernHook.Callback() {
                            override fun afterHookedMethod(p: ModernHook.Param) {
                                if (StoreHook.RAW.get() || p.hasThrowable()) return
                                try {
                                    p.setResult(adapt(p.getResult()))
                                } catch (e: Throwable) {
                                    ModernHook.log("READ_UNCHANGED method=" + name + " reason=" + e)
                                }
                            }
                        },
                    )
                )
            } else if (name == "setApplicationEnabledSetting") {
                hooks.add(
                    ModernHook.hookMethod(
                        method,
                        object : ModernHook.Callback() {
                            override fun beforeHookedMethod(p: ModernHook.Param) {
                                if (
                                    StoreHook.RAW.get() || p.args.size < 3 || (p.args[0] !is String)
                                )
                                    return
                                val requested: Int = p.args[1] as Int
                                val user: Int =
                                    if (p.args.size >= 5 && p.args[3] is Int) p.args[3] as Int
                                    else Process.myUid() / 100000
                                if (
                                    (requested == 0 || requested == 1) &&
                                        deep(p.args[0] as String?, user)
                                ) {
                                    p.setResult(null)
                                    ModernHook.log(
                                        "ENABLE_BLOCKED package=" +
                                            p.args[0] +
                                            " process=" +
                                            process
                                    )
                                }
                            }
                        },
                    )
                )
            } else {
                hooks.add(
                    ModernHook.hookMethod(
                        method,
                        object : ModernHook.Callback() {
                            override fun afterHookedMethod(p: ModernHook.Param) {
                                if (
                                    StoreHook.RAW.get() ||
                                        p.hasThrowable() ||
                                        p.args.size == 0 ||
                                        (p.args[0] !is String)
                                )
                                    return
                                val user: Int =
                                    if (p.args.size > 1 && p.args[1] is Int) p.args[1] as Int
                                    else Process.myUid() / 100000
                                if (deep(p.args[0] as String?, user))
                                    p.setResult(
                                        if (name == "isPackageAutoDisabled") JavaBoolean.FALSE
                                        else 0
                                    )
                            }
                        },
                    )
                )
            }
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

    private fun unhookAll() {
        deoptSession?.retire()
        deoptSession = null
        for (hook in hooks) {
            try {
                hook!!.unhook()
            } catch (ignored: Throwable) {}
        }
        hooks.clear()
        hooked.clear()
    }

    companion object {
        private val PACKAGE_LIST_TYPES = setOf(
            "android.content.pm.ParceledListSlice",
            "android.content.pm.PackageInfoList",
        )
        private val RAW: ThreadLocal<Boolean> = ThreadLocal.withInitial { false }
        private val READS: MutableSet<String?>? =
            java.util.Set.of<String?>(
                "getInstalledPackages",
                "getInstalledPackagesAsUser",
                "getInstalledApplications",
                "getInstalledApplicationsAsUser",
                "getPackageInfo",
                "getPackageInfoAsUser",
                "getApplicationInfo",
                "getApplicationInfoAsUser",
            )
        private val EXCLUDED: MutableSet<String?>? =
            java.util.Set.of<String?>(
                "android",
                "com.android.systemui",
                "com.samsung.android.lool",
                "com.samsung.android.sm",
                "com.samsung.android.sm_cn",
            )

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
