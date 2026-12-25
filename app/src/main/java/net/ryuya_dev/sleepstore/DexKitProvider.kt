package net.ryuya_dev.sleepstore

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import java.io.File
import org.luckypray.dexkit.DexKitBridge

/** アプリ内でフレームワークを解析し、機能別の結果を端末保護ストレージとフレームワークに保存する。 */
internal object DexKitProvider {
    private const val TAG = "SleepStore"
    private const val PREFS_NAME = "dexkit_feature_cache"
    private val scanLock = Any()
    private var nativeLoaded = false

    fun warmupAll(context: Context, remote: SharedPreferences?) {
        val jar = File(DexFeatureCache.FRAMEWORK_JAR).takeIf { it.isFile && it.canRead() } ?: return
        val prefs = context.createDeviceProtectedStorageContext()
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        warmupWithScanner(SleepStoreDexResolvers.ALL_FEATURES, jar, prefs, remote, batchScanner = { missing ->
            if (!nativeLoaded) {
                System.loadLibrary("dexkit")
                nativeLoaded = true
            }
            DexKitBridge.create(jar.path).use { bridge ->
                bridge.setThreadNum(2)
                missing.associateWith { feature ->
                    runCatching { SleepStoreDexResolvers.scanFeature(feature, bridge) }
                }
            }
        })
    }

    /** 一時的な失敗は負キャッシュにせず、他の機能の取得済み結果だけでも同期する。 */
    internal fun warmupWithScanner(
        features: Set<String>,
        jar: File,
        prefs: SharedPreferences,
        remote: SharedPreferences?,
        batchScanner: (List<String>) -> Map<String, Result<Map<String, String>?>>,
        warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
    ) = synchronized(scanLock) {
        val keys = features.associateWith { DexFeatureCache.buildKey(it, jar) }
        val entries = linkedMapOf<String, String>()
        val missing = features.filter { feature ->
            val key = keys.getValue(feature)
            val cached = prefs.getString(key, null)
            if (cached != null && DexFeatureCache.decode(cached) != null) {
                entries[key] = cached
                false
            } else {
                true
            }
        }
        if (missing.isNotEmpty()) {
            val results = runCatching { batchScanner(missing) }.getOrElse {
                warnLogger("DEXKIT_WARMUP_FAILED", it)
                emptyMap()
            }
            for (feature in missing) {
                val result = results[feature] ?: continue
                if (result.isFailure) {
                    warnLogger("DEXKIT_WARMUP_FEATURE_FAILED feature=$feature", result.exceptionOrNull())
                    continue
                }
                val found = result.getOrNull().orEmpty()
                entries[keys.getValue(feature)] = DexFeatureCache.encode(found.isNotEmpty(), found)
            }
            saveChanges(prefs, entries, "LOCAL", warnLogger)
        }
        if (remote != null) saveChanges(remote, entries, "REMOTE", warnLogger)
    }

    /** 古い世代の削除と全機能の変更を一度で確定し、差分がなければ編集自体を行わない。 */
    private fun saveChanges(
        prefs: SharedPreferences,
        entries: Map<String, String>,
        destination: String,
        warnLogger: (String, Throwable?) -> Unit,
    ) {
        if (entries.isEmpty()) return
        runCatching {
            val current = prefs.all
            val features = entries.keys.mapTo(hashSetOf()) { it.substringBefore('|') }
            val obsolete = current.keys.filter {
                it !in entries && '|' in it && it.substringBefore('|') in features
            }
            val changes = entries.filter { (key, value) -> current[key] != value }
            if (changes.isEmpty() && obsolete.isEmpty()) return
            val editor = prefs.edit()
            for (key in obsolete) editor.remove(key)
            for ((key, value) in changes) editor.putString(key, value)
            if (!editor.commit()) warnLogger("DEXKIT_${destination}_COMMIT_FAILED", null)
        }.onFailure { warnLogger("DEXKIT_${destination}_WRITE_FAILED", it) }
    }

    private fun defaultWarnLog(message: String, error: Throwable?) {
        if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
    }
}
