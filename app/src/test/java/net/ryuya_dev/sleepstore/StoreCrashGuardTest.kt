package net.ryuya_dev.sleepstore

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class StoreCrashGuardTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun blocksAfterThreeConsecutiveCrashesWithinWindow() {
        val guardDir = File(tempFolder.root, StoreCrashGuard.SUBDIR_NAME)
        var now = 10_000L
        val warnings = mutableListOf<String>()
        val guard = StoreCrashGuard(
            guardDir = guardDir,
            processName = "com.android.vending",
            moduleVersion = 20,
            storeVersion = "100|10:20",
            fingerprint = "fp-1",
            clock = { now },
            warnLogger = { msg, _ -> warnings.add(msg) },
        )

        assertTrue(guard.beginAttempt())
        now += 10_000L
        assertTrue(guard.beginAttempt())
        now += 10_000L
        assertTrue(guard.beginAttempt())
        now += 10_000L

        // 3 回連続未完了の次の起動で抑止される。
        assertFalse(guard.beginAttempt())
        assertTrue(guard.readState()?.blocked == true)
        assertTrue(warnings.any { it.contains("STORE_CRASH_GUARD_BLOCKED") })
        assertEquals("guard_com.android.vending.properties", guard.stateFile.name)
        assertFalse(File("${guard.stateFile.path}.tmp").exists())
    }

    @Test
    fun isolatesDifferentProcessesInSeparateGuardFiles() {
        val guardDir = File(tempFolder.root, StoreCrashGuard.SUBDIR_NAME)
        var now = 1_000L
        val mainGuard = StoreCrashGuard(
            guardDir = guardDir,
            processName = "com.android.vending",
            moduleVersion = 20,
            storeVersion = "100",
            fingerprint = "fp-1",
            clock = { now },
            warnLogger = { _, _ -> },
        )
        val bgGuard = StoreCrashGuard(
            guardDir = guardDir,
            processName = "com.android.vending:background",
            moduleVersion = 20,
            storeVersion = "100",
            fingerprint = "fp-1",
            clock = { now },
            warnLogger = { _, _ -> },
        )

        assertNotEquals(mainGuard.stateFile.name, bgGuard.stateFile.name)
        assertEquals("guard_com.android.vending_background.properties", bgGuard.stateFile.name)

        // メインプロセス側をブロックさせてもバックグラウンドプロセス側は独立して動作する。
        repeat(3) {
            assertTrue(mainGuard.beginAttempt())
            now += 5_000L
        }
        assertFalse(mainGuard.beginAttempt())
        assertTrue(bgGuard.beginAttempt())
        assertFalse(bgGuard.readState()?.blocked ?: true)
    }

    @Test
    fun expiresOldCrashOutsideSixHundredSecondWindowAndResetsOnHealthy() {
        val guardDir = File(tempFolder.root, StoreCrashGuard.SUBDIR_NAME)
        var now = 1_000L
        val guard = StoreCrashGuard(
            guardDir = guardDir,
            processName = "com.sec.android.app.samsungapps",
            moduleVersion = 20,
            storeVersion = "200",
            fingerprint = "fp-1",
            clock = { now },
            warnLogger = { _, _ -> },
        )

        assertTrue(guard.beginAttempt())
        now += 5_000L
        assertTrue(guard.beginAttempt()) // failures = 1
        now += StoreCrashGuard.WINDOW_MS + 1L
        assertTrue(guard.beginAttempt()) // 窓超過により failures = 0
        assertEquals(0, guard.readState()?.consecutiveFailures)

        now += StoreCrashGuard.HEALTHY_DELAY_MS
        guard.healthy()
        val healthyState = guard.readState()
        assertNotNull(healthyState)
        assertFalse(healthyState!!.pending)
        assertEquals(0, healthyState.consecutiveFailures)
        assertFalse(healthyState.blocked)
    }

    @Test
    fun unblocksOnModuleStoreFingerprintOrResetEpochChange() {
        val guardDir = File(tempFolder.root, StoreCrashGuard.SUBDIR_NAME)
        var now = 1_000L

        fun blockGuard(guard: StoreCrashGuard, epoch: Long = 0L) {
            repeat(3) {
                assertTrue(guard.beginAttempt(epoch))
                now += 5_000L
            }
            assertFalse(guard.beginAttempt(epoch))
        }

        val initial = StoreCrashGuard(guardDir, "com.android.vending", 20, "s1", "fp1", clock = { now }, warnLogger = { _, _ -> })
        blockGuard(initial)

        // 1. モジュール版更新で解除
        val modUpdated = StoreCrashGuard(guardDir, "com.android.vending", 21, "s1", "fp1", clock = { now }, warnLogger = { _, _ -> })
        now += 5_000L
        assertTrue(modUpdated.beginAttempt())
        assertTrue(modUpdated.readState()?.pending == true)
        now += 5_000L
        assertTrue(modUpdated.beginAttempt())
        now += 5_000L
        assertTrue(modUpdated.beginAttempt())
        now += 5_000L
        assertFalse(modUpdated.beginAttempt())

        // 2. ストアアプリ版更新で解除
        val storeUpdated = StoreCrashGuard(guardDir, "com.android.vending", 21, "s2", "fp1", clock = { now }, warnLogger = { _, _ -> })
        now += 5_000L
        assertTrue(storeUpdated.beginAttempt())
        assertEquals("s2", storeUpdated.readState()?.storeVersion)
        now += 5_000L
        assertTrue(storeUpdated.beginAttempt())
        now += 5_000L
        assertTrue(storeUpdated.beginAttempt())
        now += 5_000L
        assertFalse(storeUpdated.beginAttempt())

        // 3. Build.FINGERPRINT 更新で解除
        val otaUpdated = StoreCrashGuard(guardDir, "com.android.vending", 21, "s2", "fp2", clock = { now }, warnLogger = { _, _ -> })
        now += 5_000L
        assertTrue(otaUpdated.beginAttempt())
        assertEquals("fp2", otaUpdated.readState()?.fingerprint)
        now += 5_000L
        assertTrue(otaUpdated.beginAttempt())
        now += 5_000L
        assertTrue(otaUpdated.beginAttempt())
        now += 5_000L
        assertFalse(otaUpdated.beginAttempt())

        // 4. RemotePreferences の resetEpoch 更新で解除
        now += 5_000L
        assertTrue(otaUpdated.beginAttempt(remoteResetEpoch = 1L))
        val afterReset = otaUpdated.readState()
        assertNotNull(afterReset)
        assertFalse(afterReset!!.blocked)
        assertTrue(afterReset.pending)
        assertEquals(1L, afterReset.resetEpoch)
    }

    @Test
    fun hotReloadCancelsOldTimerAndClearsPendingSafely() {
        val guardDir = File(tempFolder.root, StoreCrashGuard.SUBDIR_NAME)
        val guard = StoreCrashGuard(
            guardDir = guardDir,
            processName = "com.android.vending",
            moduleVersion = 20,
            storeVersion = "100",
            fingerprint = "fp-1",
            warnLogger = { _, _ -> },
        )

        val cancelled = AtomicInteger(0)
        assertTrue(guard.beginAttempt())
        StoreCrashGuard.scheduleHealthyWith(
            delayMs = StoreCrashGuard.HEALTHY_DELAY_MS,
            action = { guard.healthy() },
            scheduleFn = { _, _ -> { cancelled.incrementAndGet() } },
        )
        StoreCrashGuard.cancelScheduledHealthy()
        guard.clearPending()
        assertEquals(1, cancelled.get())
        assertFalse(guard.readState()?.pending ?: true)

        // 再予約時は前のタイマーを必ずキャンセルしてから張り直す。
        StoreCrashGuard.scheduleHealthyWith(
            delayMs = StoreCrashGuard.HEALTHY_DELAY_MS,
            action = { guard.healthy() },
            scheduleFn = { _, _ -> { cancelled.incrementAndGet() } },
        )
        StoreCrashGuard.scheduleHealthyWith(
            delayMs = StoreCrashGuard.HEALTHY_DELAY_MS,
            action = { guard.healthy() },
            scheduleFn = { _, _ -> { cancelled.incrementAndGet() } },
        )
        assertEquals(2, cancelled.get())
        StoreCrashGuard.cancelScheduledHealthy()
        assertEquals(3, cancelled.get())
    }

    @Test
    fun concurrentAccessRemainsConsistentUnderFileChannelLock() {
        val guardDir = File(tempFolder.root, StoreCrashGuard.SUBDIR_NAME)
        val guard = StoreCrashGuard(
            guardDir = guardDir,
            processName = "com.android.vending",
            moduleVersion = 20,
            storeVersion = "100",
            fingerprint = "fp-1",
            warnLogger = { _, _ -> },
        )
        val pool = Executors.newFixedThreadPool(4)
        try {
            val tasks = (1..16).map { idx ->
                Callable {
                    if (idx % 2 == 0) guard.healthy() else guard.readState()
                }
            }
            pool.invokeAll(tasks).forEach { it.get(5, TimeUnit.SECONDS) }
            val state = guard.readState()
            assertNotNull(state)
            assertFalse(state!!.blocked)
        } finally {
            pool.shutdownNow()
        }
    }
}
