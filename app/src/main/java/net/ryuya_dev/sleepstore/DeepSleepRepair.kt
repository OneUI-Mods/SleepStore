package net.ryuya_dev.sleepstore

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.Process
import android.util.Xml
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.io.IOException
import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/** ディープスリープ解除済みアプリの検出・修復ツール（メーカー名縛りなし・SDK とメソッド契約で判定）。 */
internal object DeepSleepRepair {
    val supported: Boolean
        get() = isSupported()

    /** SDK 条件（Android 17+）と IPackageManager.isPackageAutoDisabled 契約の一致で動作可否を判定する。 */
    internal fun isSupported(
        sdkInt: Int = Build.VERSION.SDK_INT,
        contractCheck: () -> Boolean = ::hasAutoDisableContract,
    ): Boolean = sdkInt >= 37 && contractCheck()

    /** フレームワークの IPackageManager に自動無効化判定メソッド契約が存在するかを検証する。 */
    internal fun hasAutoDisableContract(loader: ClassLoader? = null): Boolean = runCatching {
        val contract = Class.forName("android.content.pm.IPackageManager", false, loader)
        val method = contract.getMethod(
            "isPackageAutoDisabled",
            String::class.java,
            Int::class.javaPrimitiveType,
        )
        !Modifier.isStatic(method.modifiers) && method.returnType == Boolean::class.javaPrimitiveType
    }.getOrDefault(false)

    fun run(context: Context, packages: List<String>? = null): JSONObject {
        check(supported)
        val user = Process.myUid() / 100000
        val apk = context.applicationInfo.sourceDir
        val mode = if (packages == null) "scan" else "repair"
        val args = listOf(mode, user.toString()) + packages.orEmpty()
        check(packages.orEmpty().all(DeepSleepRepairPolicy.packageName::matches))
        val command = "CLASSPATH=${quote(apk)} exec /system/bin/timeout -k 2 28 " +
            "/system/bin/app_process /system/bin ${DeepSleepRepairMain::class.java.name} ${args.joinToString(" ")}"
        val result = ProcessBuilder("/system/bin/timeout", "-k", "2", "35", "su", "-c", command)
            .redirectErrorStream(true).start()
        try {
            result.outputStream.close()
            val output = result.inputStream.bufferedReader().use { it.readLines() }
            val line = output.lastOrNull { it.startsWith("SLEEPSTORE_RESULT ") }
            if (result.waitFor() != 0 || line == null) throw IOException("Root repair unavailable")
            return JSONObject(line.removePrefix("SLEEPSTORE_RESULT "))
        } finally {
            result.destroy()
        }
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}

/** 開始・確認・結果の消費はメインスレッドで行い、画面の再生成中も同じ処理を引き継ぐ。 */
internal object RepairCoordinator {
    sealed interface State {
        data object Running : State
        data object Unavailable : State
        data class Candidates(val packages: List<String>) : State
        data class Completed(val repaired: Int, val skipped: Int, val failed: Int) : State
    }

    private val worker = BackgroundExecutors.serial("SleepStore-repair", daemon = true)
    private val current = MutableLiveData<State?>(null)
    val state: LiveData<State?> get() = current

    fun start(context: Context, confirmed: State.Candidates? = null) {
        if (current.value !== confirmed) return
        val app = context.applicationContext
        val packages = confirmed?.packages
        current.value = State.Running
        worker.execute {
            val result = runCatching {
                val response = DeepSleepRepair.run(app, packages)
                if (packages == null) {
                    val names = response.getJSONArray("packages")
                    State.Candidates(List(names.length()) { names.getString(it) })
                } else {
                    State.Completed(
                        response.getJSONArray("repaired").length(),
                        response.getInt("skipped"),
                        response.getJSONArray("failed").length(),
                    )
                }
            }.getOrDefault(State.Unavailable)
            current.postValue(result)
        }
    }

    fun dismiss(result: State) {
        if (current.value === result && result !== State.Running) current.value = null
    }
}

internal object DeepSleepRepairMain {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            check(Process.myUid() == 0 && DeepSleepRepair.supported)
            val mode = args[0]
            val user = args[1].toInt()
            check(user >= 0 && mode in setOf("scan", "repair"))
            val confirmed = args.drop(2).toSet()
            check(confirmed.all(DeepSleepRepairPolicy.packageName::matches))

            val candidates = scan(user)
            val pm = RepairPackageManager(user)
            val ready = candidates.filter { (name, uid) -> pm.canRepair(name, uid) }
            val repaired = mutableListOf<String>()
            val failed = mutableListOf<String>()
            if (mode == "repair") {
                for ((name, uid) in ready) {
                    if (name !in confirmed) continue
                    if (runCatching { pm.restore(name, uid) }.getOrDefault(false)) repaired.add(name)
                    else failed.add(name)
                }
            }
            val result = JSONObject()
                .put("packages", JSONArray(ready.keys.sorted()))
                .put("repaired", JSONArray(repaired))
                .put("failed", JSONArray(failed))
                .put("skipped", if (mode == "repair") (confirmed - ready.keys).size else 0)
            println("SLEEPSTORE_RESULT $result")
        } catch (error: Exception) {
            System.err.println("SleepStore repair unavailable: ${error.javaClass.simpleName}")
            kotlin.system.exitProcess(1)
        }
    }

    private fun scan(user: Int): Map<String, Int> {
        val mars = readCommand("/system/bin/dumpsys", "-t", "6", "activity", "mars") { it.readText() }
        check("-curLv " in mars && "-maxLv " in mars)
        val asleep = DeepSleepRepairPolicy.sleepingPackages(mars, user)
        if (asleep.isEmpty()) return emptyMap()

        return readCommand("/system/bin/abx2xml", "/data/system/users/$user/package-restrictions.xml", "-") { reader ->
            val xml = Xml.newPullParser().apply { setInput(reader) }
            val candidates = mutableMapOf<String, Int>()
            while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType != XmlPullParser.START_TAG || xml.depth != 2 || xml.name != "pkg") continue
                val name = xml.getAttributeValue(null, "name") ?: continue
                val uid = asleep[name] ?: continue
                if (
                    DeepSleepRepairPolicy.wasResetByStore(
                        xml.getAttributeValue(null, "enabled"),
                        xml.getAttributeValue(null, "enabledCaller"),
                        xml.getAttributeValue(null, "stopped"),
                    )
                ) candidates[name] = uid
            }
            candidates
        }
    }

    private fun <T> readCommand(vararg command: String, read: (java.io.Reader) -> T): T {
        val process = ProcessBuilder(*command).redirectError(java.io.File("/dev/null")).start()
        try {
            val result = process.inputStream.bufferedReader().use(read)
            check(process.waitFor() == 0)
            return result
        } finally {
            process.destroy()
        }
    }

    private class RepairPackageManager(private val user: Int) {
        private val contract = Class.forName("android.content.pm.IPackageManager")
        private val binder = Class.forName("android.os.ServiceManager")
            .getMethod("getService", String::class.java).invoke(null, "package") as IBinder
        private val remote = Class.forName("android.content.pm.IPackageManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        private val intType = Int::class.javaPrimitiveType
        private val enabled = contract.getMethod("getApplicationEnabledSetting", String::class.java, intType)
        private val info = contract.getMethod(
            "getApplicationInfo", String::class.java, Long::class.javaPrimitiveType, intType,
        )
        private val set = contract.getMethod(
            "setApplicationEnabledSetting", String::class.java, intType, intType, intType, String::class.java,
        )
        private val autoDisabled = contract.getMethod("isPackageAutoDisabled", String::class.java, intType)

        fun canRepair(name: String, uid: Int): Boolean {
            val app = info.invoke(remote, name, PackageManager.MATCH_DISABLED_COMPONENTS.toLong(), user)
                as? ApplicationInfo ?: return false
            return app.uid == uid &&
                (app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) == 0 &&
                (app.flags and ApplicationInfo.FLAG_STOPPED) != 0 &&
                enabled.invoke(remote, name, user) == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        }

        fun restore(name: String, uid: Int): Boolean {
            if (!canRepair(name, uid)) return false
            // Samsung のパッケージ管理が自動無効化の識別に使う呼び出し元を指定する。
            set.invoke(remote, name, PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED, 0, user, "auto_disabler")
            return autoDisabled.invoke(remote, name, user) == true
        }
    }
}
