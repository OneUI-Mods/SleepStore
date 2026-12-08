package net.ryuya_dev.sleepstore

import android.content.SharedPreferences
import android.os.Build
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * ストアアプリプロセス側で framework.jar 向けの機能別 DexKit 解決結果を
 * RemotePreferences 経由で即座に参照するキャッシュヘルパー。
 */
internal object DexFeatureCache {
    const val FRAMEWORK_JAR = "/system/framework/framework.jar"
    const val REMOTE_GROUP = "dexkit_cache"
    const val SCHEMA_VERSION = 2
    private const val STATE_READY = "ready"
    private const val STATE_MISSING = "missing"

    internal data class CachedEntry(val ready: Boolean, val bindings: Map<String, String>)

    private val memory = ConcurrentHashMap<String, CachedEntry>()
    @Volatile private var remotePrefs: SharedPreferences? = null

    /** フック側から参照する読み取り専用 RemotePreferences を設定する。 */
    fun configureRemote(prefs: SharedPreferences?) {
        remotePrefs = prefs
    }

    /**
     * スキーマ版・モジュール版・Build.FINGERPRINT・対象 JAR メタデータを含むキャッシュキーを生成する。
     */
    internal fun buildKey(
        feature: String,
        jar: File,
        schemaVersion: Int = SCHEMA_VERSION,
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = safeFingerprint(),
    ): String = "$feature|s$schemaVersion|v$moduleVersion|$fingerprint|${jar.length()}|${jar.lastModified()}|${jar.path}"

    /** 機能単位でメモリキャッシュまたは RemotePreferences から解決結果を取得する。 */
    fun resolve(feature: String, jarPath: String = FRAMEWORK_JAR): Map<String, String>? {
        val jar = File(jarPath).takeIf { it.isFile && it.canRead() } ?: return null
        val key = buildKey(feature, jar)
        memory[key]?.let { cached ->
            return cached.bindings.takeIf { cached.ready }
        }
        val raw = runCatching { remotePrefs?.getString(key, null) }.getOrNull() ?: return null
        val entry = decode(raw) ?: return null
        memory[key] = entry
        return entry.bindings.takeIf { entry.ready }
    }

    internal fun clearMemoryForTest() {
        memory.clear()
    }

    internal fun encode(ready: Boolean, bindings: Map<String, String>): String = buildString {
        append(if (ready) STATE_READY else STATE_MISSING)
        for ((k, v) in bindings) append('\n').append(k).append('=').append(v)
    }

    internal fun decode(raw: String): CachedEntry? {
        val lines = raw.split('\n')
        val state = lines.firstOrNull()?.takeIf { it == STATE_READY || it == STATE_MISSING } ?: return null
        val bindings = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val sep = line.indexOf('=')
            if (sep <= 0) continue
            bindings[line.substring(0, sep)] = line.substring(sep + 1)
        }
        return CachedEntry(ready = state == STATE_READY, bindings = bindings)
    }

    internal fun safeFingerprint(): String =
        runCatching { Build.FINGERPRINT }.getOrNull().orEmpty().ifBlank { "unknown" }
}
