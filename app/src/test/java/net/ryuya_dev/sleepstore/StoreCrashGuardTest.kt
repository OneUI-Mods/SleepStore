package net.ryuya_dev.sleepstore

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.pm.ApplicationInfo
import dev.ryuya.xposedkit.HotReloadGate
import java.io.File
import net.ryuya_dev.sleepstore.StoreCrashGuard.ExitRecord
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.CountDownLatch
import net.ryuya_dev.sleepstore.StoreCrashGuard.ResetStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
        assertTrue(guard.beginAttempt()) // 失敗数は 1
        now += StoreCrashGuard.WINDOW_MS + 1L
        assertTrue(guard.beginAttempt()) // 時間窓の超過により失敗数は 0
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

        assertTrue(guard.beginAttempt(currentPid = 10))
        guard.scheduleHealthy(10)
        assertTrue(guard.retire())
        assertTrue(guard.retire())
        assertFalse(guard.readState()!!.pending)
        assertEquals(0L, guard.readState()!!.lastHealthyMs)
    }

    @Test
    fun schedulerTerminatesOnCompletionAndOnCancellation() {
        val completed = Executors.newSingleThreadScheduledExecutor()
        val recorded = CountDownLatch(1)
        val first = StoreCrashGuard.HealthyTimer(0L, completed) { recorded.countDown() }
        try {
            assertTrue(recorded.await(5, TimeUnit.SECONDS))
            assertTrue(completed.awaitTermination(5, TimeUnit.SECONDS))
            assertTrue(completed.isShutdown)
            assertTrue(first.stopAndAwait())
        } finally {
            completed.shutdownNow()
        }
        val cancelled = Executors.newSingleThreadScheduledExecutor()
        val second = StoreCrashGuard.HealthyTimer(60_000L, cancelled) { error("解除したタイマーが発火した") }
        try {
            assertTrue(second.stopAndAwait())
            assertTrue(cancelled.isShutdown)
            assertTrue(cancelled.isTerminated)
        } finally {
            cancelled.shutdownNow()
        }
    }

    @Test
    fun busyTimerRejectsReloadUntilWorkerStops() {
        val gate = HotReloadGate()
        gate.track()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadScheduledExecutor()
        val timer = StoreCrashGuard.HealthyTimer(0, executor) {
            entered.countDown()
            release.await(10, TimeUnit.SECONDS)
        }
        gate.addRequiredRetireAction { timer.stopAndAwait(0) }
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertFalse(gate.tryRetire {})
            assertFalse(gate.isFullyRetired)
            release.countDown()
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS))
            assertTrue(gate.tryRetire {})
            assertTrue(gate.isFullyRetired)
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test
    fun staleHealthyAndClearCannotChangeSamePidAndSameMillisecond() {
        val dir = tempFolder.newFolder()
        fun instance(version: Int) = StoreCrashGuard(dir, "store", version, clock = { 100L })
        val old = instance(28)
        assertTrue(old.beginAttempt(currentPid = 42))
        assertTrue(old.needsDiagnostic)
        val firstId = old.readState()!!.attemptId
        val next = instance(28)
        assertTrue(next.beginAttempt(currentPid = 42))
        assertFalse(next.needsDiagnostic)
        val expected = next.readState()!!
        assertNotEquals(firstId, expected.attemptId)
        old.healthy(42)
        old.clearPending()
        assertEquals(expected, next.readState())
        assertTrue(next.beginAttempt(currentPid = 42))
        next.healthy(42, expected.attemptId)
        next.clearPending(expected.attemptId)
        assertTrue(next.readState()!!.pending)
        val updated = instance(29)
        assertTrue(updated.beginAttempt(currentPid = 42))
        assertTrue(updated.needsDiagnostic)
        val state = updated.readState()!!
        // 試行識別子が偶然同じでも、異なるモジュール版なら書き込まない。
        next.healthy(42, state.attemptId)
        next.clearPending(state.attemptId)
        assertEquals(state, updated.readState())
        updated.healthy(42)
        assertFalse(updated.readState()!!.pending)
    }

    @Test
    fun neverFallsBackToCredentialProtectedData() {
        val info = androidRecord<ApplicationInfo>()
        info.dataDir = "/data/user/0/store"
        assertNull(StoreCrashGuard.guardDirectoryFor(info))
        info.deviceProtectedDataDir = " "
        assertNull(StoreCrashGuard.guardDirectoryFor(info))
        info.deviceProtectedDataDir = "/data/user_de/0/store"
        assertEquals(File("/data/user_de/0/store/files/sleepstore_guard"), StoreCrashGuard.guardDirectoryFor(info))
    }

    @Test
    fun failedLocalCommitIsNeverPublishedEvenIfMemoryChanged() {
        for (throws in listOf(false, true)) {
            val local = InMemorySharedPreferences().apply {
                commitSucceeds = false
                throwOnCommit = throws
            }
            val remote = InMemorySharedPreferences()
            val store = StoreCrashGuard.ResetStore(local)
            assertEquals(ResetStatus.FAILED, store.reset(remote).status)
            assertEquals(0L, store.current().epoch)
            store.sync(remote)
            assertEquals(0, remote.commitCount)
        }
    }

    @Test
    fun resetRequiresBothCommitsAndRetriesAfterReconnection() {
        for (throws in listOf(false, true)) {
            val local = InMemorySharedPreferences()
            val remote = InMemorySharedPreferences().apply {
                commitSucceeds = false
                throwOnCommit = throws
            }
            val store = StoreCrashGuard.ResetStore(local)
            assertEquals(ResetStatus.LOCAL_ONLY, store.reset(remote).status)
            val restored = StoreCrashGuard.ResetStore(local)
            assertEquals(ResetStatus.LOCAL_ONLY, restored.current().status)
            val reconnected = InMemorySharedPreferences()
            val result = restored.sync(reconnected)
            assertEquals(ResetStatus.SYNCED, result.status)
            assertEquals(1L, StoreCrashGuard.readRemoteResetEpoch(reconnected))
            assertEquals(result, StoreCrashGuard.ResetStore(local).current())
            restored.sync(reconnected)
            assertEquals(1, reconnected.commitCount)
            assertEquals(ResetStatus.SYNCED, restored.reset(reconnected).status)
            assertEquals(2L, StoreCrashGuard.readRemoteResetEpoch(reconnected))
        }
    }

    @Test
    fun failedRemoteCommitRetriesEvenWhenItsInMemoryEpochAlreadyMatches() {
        val local = InMemorySharedPreferences()
        val remote = InMemorySharedPreferences().apply { commitSucceeds = false }
        val pending = StoreCrashGuard.ResetStore(local).reset(remote)
        assertEquals(ResetStatus.LOCAL_ONLY, pending.status)
        assertEquals(pending.epoch, StoreCrashGuard.readRemoteResetEpoch(remote))
        remote.commitSucceeds = true
        val synced = StoreCrashGuard.ResetStore(local).sync(remote)
        assertEquals(ResetStatus.SYNCED, synced.status)
        assertEquals(pending.epoch, synced.epoch)
        assertEquals(2, remote.commitCount)
    }

    @Test
    fun disconnectedResetAdvancesPastExistingRemoteGeneration() {
        val store = StoreCrashGuard.ResetStore(InMemorySharedPreferences())
        val pending = store.reset(null)
        assertEquals(ResetStatus.LOCAL_ONLY, pending.status)
        assertEquals(pending, store.sync(null))
        val remote = InMemorySharedPreferences()
        remote.edit().putLong(StoreCrashGuard.KEY_RESET_EPOCH, 9).commit()
        assertEquals(ResetStatus.SYNCED, store.sync(remote).status)
        assertEquals(10L, StoreCrashGuard.readRemoteResetEpoch(remote))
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
        assertTrue(guard.beginAttempt())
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

    private var nowMs = 1_000_000L

    private fun newGuard(maxFailures: Int = 3) = StoreCrashGuard(
        guardDir = tempFolder.newFolder(),
        processName = "com.android.vending:background",
        moduleVersion = 25,
        storeVersion = "100",
        fingerprint = "fp-1",
        maxConsecutiveFailures = maxFailures,
        clock = { nowMs },
        warnLogger = { _, _ -> },
    )

    private fun exit(
        pid: Int,
        reason: Int,
        importance: Int = RunningAppProcessInfo.IMPORTANCE_CACHED,
    ) = ExitRecord(pid, reason, importance, ++nowMs)

    @Test
    fun repeatedBenignExitsNeverCountOrBlock() {
        val reasons = listOf(
            ApplicationExitInfo.REASON_EXIT_SELF,
            ApplicationExitInfo.REASON_LOW_MEMORY,
            ApplicationExitInfo.REASON_USER_REQUESTED,
            ApplicationExitInfo.REASON_USER_STOPPED,
            ApplicationExitInfo.REASON_DEPENDENCY_DIED,
            ApplicationExitInfo.REASON_PERMISSION_CHANGE,
            ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE,
            ApplicationExitInfo.REASON_PACKAGE_UPDATED,
            ApplicationExitInfo.REASON_OTHER,
            ApplicationExitInfo.REASON_FREEZER,
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE,
            ApplicationExitInfo.REASON_ANR,
        )
        for (reason in reasons) {
            val guard = newGuard()
            assertTrue(guard.beginAttempt(currentPid = 100))
            for (pid in 101..106) {
                val record = exit(pid - 1, reason)
                assertTrue("終了理由=$reason", guard.beginAttempt(currentPid = pid, exits = listOf(record)))
                val state = guard.readState()!!
                assertEquals(0, state.consecutiveFailures)
                assertFalse(state.blocked)
                assertTrue(state.pending)
                assertEquals(record.timestampMs, state.lastExitTimestamp)
            }
        }
    }

    @Test
    fun crashesAndForegroundAnrsCountAfterHealthyAndBlockOnThirdFailure() {
        val cases = listOf(
            ApplicationExitInfo.REASON_CRASH to RunningAppProcessInfo.IMPORTANCE_CACHED,
            ApplicationExitInfo.REASON_CRASH_NATIVE to RunningAppProcessInfo.IMPORTANCE_CACHED,
            ApplicationExitInfo.REASON_ANR to RunningAppProcessInfo.IMPORTANCE_FOREGROUND,
            ApplicationExitInfo.REASON_ANR to RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE,
        )
        for ((reason, importance) in cases) {
            val guard = newGuard()
            assertTrue(guard.beginAttempt(currentPid = 100))
            nowMs += StoreCrashGuard.HEALTHY_DELAY_MS
            guard.healthy()
            assertEquals(100, guard.readState()!!.lastPid)
            for (count in 1..3) {
                val record = exit(99 + count, reason, importance)
                val allowed = guard.beginAttempt(currentPid = 100 + count, exits = listOf(record))
                assertEquals(count < 3, allowed)
                assertEquals(count, guard.readState()!!.consecutiveFailures)
            }
            assertTrue(guard.readState()!!.blocked)
            assertFalse(guard.hasProvisionalBlock())
        }
    }

    @Test
    fun delayedBenignExitsRollBackEveryProvisionalFailure() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        for (pid in 101..106) {
            val reason = if (pid % 2 == 0) ApplicationExitInfo.REASON_FREEZER else ApplicationExitInfo.REASON_OTHER
            val record = exit(pid - 1, reason)
            assertTrue(guard.beginAttempt(currentPid = pid, exitsAvailable = false))
            assertTrue(guard.needsExitReconciliation())
            assertEquals(1, guard.readState()!!.consecutiveFailures)
            guard.reconcileWithExitRecords(pid, listOf(record))
            assertFalse(guard.needsExitReconciliation())
            val state = guard.readState()!!
            assertEquals(0, state.consecutiveFailures)
            assertEquals(record.timestampMs, state.lastExitTimestamp)
            assertFalse(state.blocked)
        }
    }

    @Test
    fun benignThirdExitLiftsProvisionalBlockAndKeepsTwoRealFailures() {
        for (reason in listOf(ApplicationExitInfo.REASON_OTHER, ApplicationExitInfo.REASON_FREEZER)) {
            val guard = newGuard()
            assertTrue(guard.beginAttempt(currentPid = 100))
            for (pid in 101..102) {
                val crash = exit(pid - 1, ApplicationExitInfo.REASON_CRASH)
                assertTrue(guard.beginAttempt(currentPid = pid, exits = listOf(crash)))
            }
            val record = exit(102, reason)
            assertFalse(guard.beginAttempt(currentPid = 103, exitsAvailable = false))
            assertTrue(guard.hasProvisionalBlock())
            guard.reconcileWithExitRecords(103, listOf(record))
            assertFalse(guard.hasProvisionalBlock())
            val state = guard.readState()!!
            assertFalse(state.blocked)
            assertFalse(state.pending)
            assertEquals(2, state.consecutiveFailures)
            assertTrue(guard.beginAttempt(currentPid = 104))
            assertEquals(2, guard.readState()!!.consecutiveFailures)
        }
    }

    @Test
    fun delayedCrashConfirmationCountsExactlyOnceAndKeepsBlock() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        for (count in 1..3) {
            val pid = 100 + count
            val record = exit(pid - 1, ApplicationExitInfo.REASON_CRASH)
            assertEquals(count < 3, guard.beginAttempt(currentPid = pid, exitsAvailable = false))
            assertEquals(count == 3, guard.hasProvisionalBlock())
            guard.reconcileWithExitRecords(pid, listOf(record))
            assertFalse(guard.needsExitReconciliation())
            assertEquals(count, guard.readState()!!.consecutiveFailures)
        }
        assertFalse(guard.beginAttempt(currentPid = 104))
        assertFalse(guard.hasProvisionalBlock())
    }

    @Test
    fun delayedRuntimeCrashCanBlockAndSurvivesHealthyTimer() {
        val guard = newGuard(maxFailures = 1)
        assertTrue(guard.beginAttempt(currentPid = 100))
        guard.healthy(100)
        val record = exit(100, ApplicationExitInfo.REASON_CRASH)
        assertTrue(guard.beginAttempt(currentPid = 101, exitsAvailable = false))
        assertEquals(0, guard.readState()!!.consecutiveFailures)
        guard.reconcileWithExitRecords(999, listOf(record))
        assertTrue(guard.needsExitReconciliation())
        guard.reconcileWithExitRecords(101, listOf(record))
        guard.reconcileWithExitRecords(101, listOf(record))
        guard.healthy(101)
        val state = guard.readState()!!
        assertEquals(1, state.consecutiveFailures)
        assertTrue(state.blocked)
        assertFalse(state.pending)
        assertEquals(record.timestampMs, state.lastExitTimestamp)
    }

    @Test
    fun lateBenignExitDoesNotRestoreFailuresClearedByHealthy() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        assertTrue(guard.beginAttempt(currentPid = 101))
        val record = exit(101, ApplicationExitInfo.REASON_OTHER)
        assertTrue(guard.beginAttempt(currentPid = 102, exitsAvailable = false))
        guard.healthy(102)
        guard.reconcileWithExitRecords(102, listOf(record))
        assertEquals(0, guard.readState()!!.consecutiveFailures)
        assertEquals(record.timestampMs, guard.readState()!!.lastExitTimestamp)
    }

    @Test
    fun samePidAndHistoryBeforeResetDoNotCountAsNewCrashes() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        val oldCrash = exit(100, ApplicationExitInfo.REASON_CRASH)
        val history = listOf(exit(500, ApplicationExitInfo.REASON_OTHER), oldCrash)
        assertTrue(guard.beginAttempt(remoteResetEpoch = 1, currentPid = 100, exits = history))
        repeat(4) {
            nowMs++
            assertTrue(guard.beginAttempt(currentPid = 100, exitsAvailable = false))
            assertFalse(guard.needsExitReconciliation())
            assertEquals(nowMs, guard.readState()!!.lastAttemptMs)
            assertEquals(0, guard.readState()!!.consecutiveFailures)
        }
        guard.healthy(100)
        assertEquals(history.first().timestampMs, guard.readState()!!.lastExitTimestamp)
        assertTrue(guard.beginAttempt(currentPid = 101, exits = history))
        assertEquals(0, guard.readState()!!.consecutiveFailures)
    }

    @Test
    fun onlyLatestMatchingExitMattersAndCrashWindowUsesExitTime() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        val crash = exit(100, ApplicationExitInfo.REASON_CRASH)
        val benign = exit(100, ApplicationExitInfo.REASON_OTHER)
        val unrelated = exit(500, ApplicationExitInfo.REASON_CRASH)
        assertTrue(guard.beginAttempt(currentPid = 101, exits = listOf(unrelated, benign, crash)))
        assertEquals(0, guard.readState()!!.consecutiveFailures)
        assertEquals(unrelated.timestampMs, guard.readState()!!.lastExitTimestamp)
        val stale = exit(101, ApplicationExitInfo.REASON_CRASH)
        nowMs += StoreCrashGuard.WINDOW_MS + 1
        assertTrue(guard.beginAttempt(currentPid = 102, exits = listOf(stale)))
        assertEquals(0, guard.readState()!!.consecutiveFailures)
        nowMs += StoreCrashGuard.WINDOW_MS + 1
        val recent = exit(102, ApplicationExitInfo.REASON_CRASH)
        assertTrue(guard.beginAttempt(currentPid = 103, exits = listOf(recent)))
        assertEquals(1, guard.readState()!!.consecutiveFailures)
    }

    @Test
    fun legacyStateWithoutPidOrTimestampKeepsPendingFallback() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        val legacyLines = guard.stateFile.readLines().filterNot {
            it.startsWith("last_pid=") || it.startsWith("last_exit_timestamp=")
        }
        guard.stateFile.writeText(legacyLines.joinToString("\n"))
        val legacy = guard.readState()!!
        assertEquals(StoreCrashGuard.UNKNOWN_PID, legacy.lastPid)
        assertEquals(0L, legacy.lastExitTimestamp)

        assertTrue(guard.beginAttempt(currentPid = 101, exitsAvailable = false))
        assertFalse(guard.needsExitReconciliation())
        assertEquals(1, guard.readState()!!.consecutiveFailures)
        assertEquals(101, guard.readState()!!.lastPid)
    }

    @Test
    fun unknownReasonCountsOnlyPendingAttemptsAndEmptyHistoryIsAvailable() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        val unknown = exit(100, ApplicationExitInfo.REASON_UNKNOWN)
        assertTrue(guard.beginAttempt(currentPid = 101, exits = listOf(unknown)))
        assertEquals(1, guard.readState()!!.consecutiveFailures)
        guard.healthy(101)
        val afterHealthy = exit(101, ApplicationExitInfo.REASON_UNKNOWN)
        assertTrue(guard.beginAttempt(currentPid = 102, exits = listOf(afterHealthy)))
        assertEquals(0, guard.readState()!!.consecutiveFailures)
        assertTrue(guard.beginAttempt(currentPid = 103, exits = emptyList()))
        assertEquals(1, guard.readState()!!.consecutiveFailures)
        assertFalse(guard.needsExitReconciliation())
    }

    @Test
    fun delayedExpiredCrashDoesNotCountAfterHealthy() {
        val guard = newGuard()
        assertTrue(guard.beginAttempt(currentPid = 100))
        guard.healthy(100)
        val record = exit(100, ApplicationExitInfo.REASON_CRASH)
        nowMs += StoreCrashGuard.WINDOW_MS + 1
        assertTrue(guard.beginAttempt(currentPid = 101, exitsAvailable = false))
        guard.reconcileWithExitRecords(101, listOf(record))
        val state = guard.readState()!!
        assertEquals(0, state.consecutiveFailures)
        assertEquals(record.timestampMs, state.lastExitTimestamp)
    }
}
