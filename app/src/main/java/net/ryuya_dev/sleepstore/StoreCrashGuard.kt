package net.ryuya_dev.sleepstore

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * ストアアプリ向け軽量クラッシュガード。
 *
 * ホストの DE ストレージ専用サブディレクトリ（sleepstore_guard/guard_<process>.properties）へ
 * FileChannel.lock()＋fd.sync()＋原子リネームで起動状態を保存し、ホストの filesDir 自体の権限は変更しない。
 * 600 秒以内に 3 回連続で健全化（起動 15 秒後の healthy()）前に終了した場合はフック登録を抑止する。
 * モジュール版・ストア版・Build.FINGERPRINT 更新および RemotePreferences の resetEpoch 更新で自動解除する。
 */
internal class StoreCrashGuard(
    private val guardDir: File,
    processName: String,
    private val moduleVersion: Int = BuildConfig.VERSION_CODE,
    private val storeVersion: String = "unknown",
    private val fingerprint: String = safeFingerprint(),
    private val windowMs: Long = WINDOW_MS,
    private val maxConsecutiveFailures: Int = MAX_CONSECUTIVE_FAILURES,
    private val clock: () -> Long = System::currentTimeMillis,
    private val warnLogger: (String, Throwable?) -> Unit = ::defaultWarnLog,
) {
    private val sanitizedProcess = sanitizeProcessName(processName)
    internal val stateFile: File = File(guardDir, "guard_$sanitizedProcess.properties")
    internal val lockFile: File = File(guardDir, "guard_$sanitizedProcess.lock")

    /** 永続化されるストアプロセス別クラッシュ保護状態。 */
    internal data class GuardState(
        val moduleVersion: Int,
        val storeVersion: String,
        val fingerprint: String,
        val resetEpoch: Long,
        val pending: Boolean,
        val consecutiveFailures: Int,
        val lastAttemptMs: Long,
        val blocked: Boolean,
        val lastHealthyMs: Long,
    )

    /**
     * ストアアプリでのフック登録試行を開始する。
     *
     * @param remoteResetEpoch RemotePreferences から読み取った手動リセット世代番号。
     * @return フック登録を許可する場合は true、保護発動中により抑止する場合は false。
     */
    fun beginAttempt(remoteResetEpoch: Long = 0L): Boolean = withExclusiveLock(defaultValue = true) {
        val now = clock()
        val previous = readStateLocked()
        val moduleChanged = previous != null && previous.moduleVersion != moduleVersion
        val storeChanged = previous != null && previous.storeVersion != storeVersion
        val fingerprintChanged = previous != null && previous.fingerprint != fingerprint
        val resetChanged = previous != null && remoteResetEpoch > previous.resetEpoch
        val effectiveEpoch = maxOf(remoteResetEpoch, previous?.resetEpoch ?: 0L)

        if (previous == null || moduleChanged || storeChanged || fingerprintChanged || resetChanged) {
            val fresh = GuardState(
                moduleVersion = moduleVersion,
                storeVersion = storeVersion,
                fingerprint = fingerprint,
                resetEpoch = effectiveEpoch,
                pending = true,
                consecutiveFailures = 0,
                lastAttemptMs = now,
                blocked = false,
                lastHealthyMs = 0L,
            )
            writeStateLocked(fresh)
            return@withExclusiveLock true
        }

        if (previous.blocked) {
            return@withExclusiveLock false
        }

        if (previous.pending) {
            val withinWindow = now >= previous.lastAttemptMs && (now - previous.lastAttemptMs) <= windowMs
            val nextFailures = if (withinWindow) previous.consecutiveFailures + 1 else 0
            if (nextFailures >= maxConsecutiveFailures) {
                val blockedState = previous.copy(
                    resetEpoch = effectiveEpoch,
                    pending = false,
                    consecutiveFailures = nextFailures,
                    lastAttemptMs = now,
                    blocked = true,
                )
                writeStateLocked(blockedState)
                warnLogger(
                    "STORE_CRASH_GUARD_BLOCKED process=$sanitizedProcess failures=$nextFailures version=$moduleVersion",
                    null,
                )
                return@withExclusiveLock false
            }
            val retryState = previous.copy(
                resetEpoch = effectiveEpoch,
                pending = true,
                consecutiveFailures = nextFailures,
                lastAttemptMs = now,
                blocked = false,
            )
            writeStateLocked(retryState)
            return@withExclusiveLock true
        }

        val nextAttempt = previous.copy(
            resetEpoch = effectiveEpoch,
            pending = true,
            lastAttemptMs = now,
            blocked = false,
        )
        writeStateLocked(nextAttempt)
        true
    }

    /** 起動 15 秒経過しストアアプリが安定稼働したことを記録する。 */
    fun healthy() {
        withExclusiveLock(defaultValue = Unit) {
            val now = clock()
            val previous = readStateLocked()
            val next = GuardState(
                moduleVersion = moduleVersion,
                storeVersion = storeVersion,
                fingerprint = fingerprint,
                resetEpoch = previous?.resetEpoch ?: 0L,
                pending = false,
                consecutiveFailures = 0,
                lastAttemptMs = previous?.lastAttemptMs ?: now,
                blocked = false,
                lastHealthyMs = now,
            )
            writeStateLocked(next)
        }
    }

    /** ホットリロード移行時や契約不一致によるクリーン中断時に進行中フラグのみを安全に解除する。 */
    fun clearPending() {
        withExclusiveLock(defaultValue = Unit) {
            val previous = readStateLocked() ?: return@withExclusiveLock
            if (!previous.pending) return@withExclusiveLock
            writeStateLocked(previous.copy(pending = false))
        }
    }

    /** 現在の永続化状態を読み取る（読み込み不可時は null）。 */
    fun readState(): GuardState? = withExclusiveLock(defaultValue = null) {
        readStateLocked()
    }

    private fun <T> withExclusiveLock(defaultValue: T, block: () -> T): T {
        val key = lockFile.absolutePath
        val processLock = inProcessLocks.computeIfAbsent(key) { Any() }
        return synchronized(processLock) {
            try {
                if (!guardDir.exists() && !guardDir.mkdirs() && !guardDir.exists()) {
                    warnLogger("STORE_CRASH_GUARD_MKDIR_FAILED dir=${guardDir.path}", null)
                    return@synchronized defaultValue
                }
                RandomAccessFile(lockFile, "rw").use { raf ->
                    raf.channel.use { channel ->
                        channel.lock().use {
                            block()
                        }
                    }
                }
            } catch (error: Throwable) {
                warnLogger("STORE_CRASH_GUARD_LOCK_FAILED path=${lockFile.path}", error)
                defaultValue
            }
        }
    }

    private fun readStateLocked(): GuardState? {
        if (!stateFile.isFile) return null
        return try {
            val props = Properties()
            FileInputStream(stateFile).use { props.load(it) }
            GuardState(
                moduleVersion = props.getProperty(PROP_MODULE_VERSION)?.toIntOrNull() ?: return null,
                storeVersion = props.getProperty(PROP_STORE_VERSION) ?: return null,
                fingerprint = props.getProperty(PROP_FINGERPRINT) ?: return null,
                resetEpoch = props.getProperty(PROP_RESET_EPOCH)?.toLongOrNull() ?: 0L,
                pending = props.getProperty(PROP_PENDING)?.toBooleanStrictOrNull() ?: false,
                consecutiveFailures = props.getProperty(PROP_CONSECUTIVE_FAILURES)?.toIntOrNull() ?: 0,
                lastAttemptMs = props.getProperty(PROP_LAST_ATTEMPT_MS)?.toLongOrNull() ?: 0L,
                blocked = props.getProperty(PROP_BLOCKED)?.toBooleanStrictOrNull() ?: false,
                lastHealthyMs = props.getProperty(PROP_LAST_HEALTHY_MS)?.toLongOrNull() ?: 0L,
            )
        } catch (error: Throwable) {
            warnLogger("STORE_CRASH_GUARD_READ_FAILED path=${stateFile.path}", error)
            null
        }
    }

    private fun writeStateLocked(state: GuardState) {
        val temp = File("${stateFile.path}.tmp")
        try {
            val props = Properties().apply {
                setProperty(PROP_MODULE_VERSION, state.moduleVersion.toString())
                setProperty(PROP_STORE_VERSION, state.storeVersion)
                setProperty(PROP_FINGERPRINT, state.fingerprint)
                setProperty(PROP_RESET_EPOCH, state.resetEpoch.toString())
                setProperty(PROP_PENDING, state.pending.toString())
                setProperty(PROP_CONSECUTIVE_FAILURES, state.consecutiveFailures.toString())
                setProperty(PROP_LAST_ATTEMPT_MS, state.lastAttemptMs.toString())
                setProperty(PROP_BLOCKED, state.blocked.toString())
                setProperty(PROP_LAST_HEALTHY_MS, state.lastHealthyMs.toString())
            }
            FileOutputStream(temp).use { out ->
                props.store(out, "SleepStore StoreCrashGuard")
                out.flush()
                out.fd.sync()
            }
            if (!temp.renameTo(stateFile)) {
                temp.delete()
                warnLogger("STORE_CRASH_GUARD_RENAME_FAILED path=${stateFile.path}", null)
            }
        } catch (error: Throwable) {
            runCatching { temp.delete() }
            warnLogger("STORE_CRASH_GUARD_WRITE_FAILED path=${stateFile.path}", error)
        }
    }

    companion object {
        private const val TAG = "SleepStore"
        const val SUBDIR_NAME = "sleepstore_guard"
        const val REMOTE_GROUP = "crash_guard"
        const val LOCAL_PREFS_NAME = "crash_guard_control"
        const val KEY_RESET_EPOCH = "reset_epoch"
        const val WINDOW_MS = 600_000L
        const val MAX_CONSECUTIVE_FAILURES = 3
        const val HEALTHY_DELAY_MS = 15_000L

        private const val PROP_MODULE_VERSION = "module_version"
        private const val PROP_STORE_VERSION = "store_version"
        private const val PROP_FINGERPRINT = "fingerprint"
        private const val PROP_RESET_EPOCH = "reset_epoch"
        private const val PROP_PENDING = "pending"
        private const val PROP_CONSECUTIVE_FAILURES = "consecutive_failures"
        private const val PROP_LAST_ATTEMPT_MS = "last_attempt_ms"
        private const val PROP_BLOCKED = "blocked"
        private const val PROP_LAST_HEALTHY_MS = "last_healthy_ms"

        private val inProcessLocks = ConcurrentHashMap<String, Any>()
        private val timerLock = Any()
        private var cancelPendingTimer: (() -> Unit)? = null
        private val resetLock = Any()

        private val scheduler: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { task ->
                Thread(task, "SleepStore-guard").apply { isDaemon = true }
            }
        }

        /** ホストアプリの ApplicationInfo から DE ストレージ専用サブディレクトリを解決する。 */
        fun guardDirectoryFor(appInfo: ApplicationInfo?): File? {
            if (appInfo == null) return null
            val baseDir = appInfo.deviceProtectedDataDir?.takeIf { it.isNotBlank() }
                ?: appInfo.dataDir?.takeIf { it.isNotBlank() }
                ?: return null
            return File(File(baseDir, "files"), SUBDIR_NAME)
        }

        /** ホストストアアプリのバージョン識別子（longVersionCode と APK メタデータ）を解決する。 */
        fun resolveStoreVersion(appInfo: ApplicationInfo?): String {
            if (appInfo == null) return "unknown"
            val longCode = runCatching {
                appInfo.javaClass.getField("longVersionCode").getLong(appInfo)
            }.getOrNull()
            val apk = appInfo.sourceDir?.let(::File)
            val stamp = if (apk != null && apk.isFile) "${apk.length()}:${apk.lastModified()}" else "noapk"
            return if (longCode != null && longCode > 0L) "$longCode|$stamp" else stamp
        }

        /** プロセス名を安全なファイル名サフィックスへ正規化する。 */
        internal fun sanitizeProcessName(processName: String): String {
            val cleaned = processName.trim().replace(Regex("[^A-Za-z0-9._-]"), "_")
            return cleaned.ifBlank { "default" }
        }

        /** 起動 15 秒後の healthy() 実行を予約する。既存タイマーがあれば先に解除する。 */
        fun scheduleHealthy(
            delayMs: Long = HEALTHY_DELAY_MS,
            action: () -> Unit,
        ) {
            scheduleHealthyWith(delayMs, action) { runnable, delay ->
                val future: ScheduledFuture<*> = scheduler.schedule(runnable, delay, TimeUnit.MILLISECONDS)
                ; { future.cancel(false) }
            }
        }

        /** テスト差し替え可能なスケジューラ経由で遅延 healthy() を予約する。 */
        internal fun scheduleHealthyWith(
            delayMs: Long = HEALTHY_DELAY_MS,
            action: () -> Unit,
            scheduleFn: (Runnable, Long) -> () -> Unit,
        ) {
            synchronized(timerLock) {
                cancelPendingTimer?.invoke()
                cancelPendingTimer = null
                val task = Runnable {
                    synchronized(timerLock) {
                        cancelPendingTimer = null
                    }
                    action()
                }
                cancelPendingTimer = scheduleFn(task, delayMs)
            }
        }

        /** 予約済みの健全化タイマーを確実に解除する（ホットリロード時および再初期化時用）。 */
        fun cancelScheduledHealthy() {
            synchronized(timerLock) {
                cancelPendingTimer?.invoke()
                cancelPendingTimer = null
            }
        }

        /** RemotePreferences からリセット世代番号を読み取る（読み取り専用・失敗時は 0）。 */
        fun readRemoteResetEpoch(remotePrefs: SharedPreferences?): Long =
            runCatching { remotePrefs?.getLong(KEY_RESET_EPOCH, 0L) ?: 0L }.getOrDefault(0L)

        /** アプリ側 DE ストレージからリセット世代番号を読み取る。 */
        fun readLocalResetEpoch(context: Context): Long = runCatching {
            deControlPrefs(context).getLong(KEY_RESET_EPOCH, 0L)
        }.getOrDefault(0L)

        /**
         * 設定 UI からの手動リセットを実行し、resetEpoch を DE ストレージと RemotePreferences へ
         * 同期 commit() で永続化する。
         */
        fun incrementResetEpoch(context: Context, remotePrefs: SharedPreferences?): Long =
            synchronized(resetLock) {
                val localPrefs = deControlPrefs(context)
                val currentLocal = localPrefs.getLong(KEY_RESET_EPOCH, 0L)
                val currentRemote = readRemoteResetEpoch(remotePrefs)
                val nextEpoch = maxOf(currentLocal, currentRemote) + 1L
                localPrefs.edit().putLong(KEY_RESET_EPOCH, nextEpoch).commit()
                if (remotePrefs != null) {
                    runCatching {
                        remotePrefs.edit().putLong(KEY_RESET_EPOCH, nextEpoch).commit()
                    }.onFailure { error ->
                        defaultWarnLog("STORE_CRASH_GUARD_REMOTE_RESET_FAILED epoch=$nextEpoch", error)
                    }
                }
                nextEpoch
            }

        /** ローカル DE ストレージに保存された resetEpoch を XposedService 接続後の RemotePreferences へ同期する。 */
        fun syncResetEpochToRemote(context: Context, remotePrefs: SharedPreferences?) {
            if (remotePrefs == null) return
            synchronized(resetLock) {
                val localEpoch = readLocalResetEpoch(context)
                val remoteEpoch = readRemoteResetEpoch(remotePrefs)
                if (localEpoch > remoteEpoch) {
                    runCatching {
                        remotePrefs.edit().putLong(KEY_RESET_EPOCH, localEpoch).commit()
                    }.onFailure { error ->
                        defaultWarnLog("STORE_CRASH_GUARD_REMOTE_SYNC_FAILED epoch=$localEpoch", error)
                    }
                }
            }
        }

        private fun deControlPrefs(context: Context): SharedPreferences =
            context.createDeviceProtectedStorageContext()
                .getSharedPreferences(LOCAL_PREFS_NAME, Context.MODE_PRIVATE)

        internal fun safeFingerprint(): String =
            runCatching { Build.FINGERPRINT }.getOrNull().orEmpty().ifBlank { "unknown" }

        private fun defaultWarnLog(message: String, error: Throwable?) {
            runCatching {
                if (error != null) Log.w(TAG, message, error) else Log.w(TAG, message)
            }
        }
    }
}
