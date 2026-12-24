package net.ryuya_dev.sleepstore

import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreHookLifecycleTest {
    private val storeHook = StoreHook()
    private val loader = checkNotNull(javaClass.classLoader)
    private val validState = arrayOf<Any?>(STORE, loader, null)
    private val events = mutableListOf<String>()

    @Test
    fun acceptsStoreMainAndBackgroundProcessesAndSettingsApp() {
        assertTrue(StoreHook.isEligibleStoreProcess(STORE, STORE, isFirstPackage = true, isIsolated = false))
        assertTrue(StoreHook.isEligibleStoreProcess(STORE, "$STORE:background", isFirstPackage = true, isIsolated = false))
        val settings = BuildConfig.APPLICATION_ID
        assertTrue(StoreHook.isEligibleStoreProcess(settings, settings, isFirstPackage = true, isIsolated = false))
    }

    @Test
    fun rejectsIsolatedSecondaryPackageAndSystemProcessesEvenForSettingsApp() {
        for (pkg in listOf(STORE, BuildConfig.APPLICATION_ID)) {
            assertFalse(StoreHook.isEligibleStoreProcess(pkg, pkg, isFirstPackage = true, isIsolated = true))
            assertFalse(StoreHook.isEligibleStoreProcess(pkg, pkg, isFirstPackage = false, isIsolated = false))
            for (process in listOf("system", "system_server")) {
                assertFalse(StoreHook.isEligibleStoreProcess(pkg, process, isFirstPackage = true, isIsolated = false))
            }
        }
    }

    @Test
    fun excludesAllProcessesOfSystemAndDeviceCarePackages() {
        val excluded = listOf(
            "android",
            "com.android.systemui",
            "com.samsung.android.lool",
            "com.samsung.android.sm",
            "com.samsung.android.sm_cn",
        )
        for (pkg in excluded) {
            for (process in listOf(pkg, "$pkg:background")) {
                assertFalse(process, StoreHook.isEligibleStoreProcess(pkg, process, isFirstPackage = true, isIsolated = false))
            }
        }
    }

    @Test
    fun malformedStateSkipsInstallAndReleasesEveryOldHook() {
        val invalidStates = listOf(
            null,
            STORE,
            emptyArray<Any?>(),
            arrayOf(STORE),
            arrayOf(STORE, loader),
            arrayOf(1, loader, null),
            arrayOf(STORE, "loader", null),
            arrayOf(STORE, loader, "info"),
        )
        for (state in invalidStates) {
            events.clear()
            val result = storeHook.runHotReloadTransition(
                oldHandles = oldHandles(),
                attachModule = { events += "attach" },
                readSavedInstanceState = { state },
                install = { _, _, _ -> error("不正な保存状態で登録が実行された") },
            )
            assertNull(result)
            assertReleasedAfter("attach")
        }
    }

    @Test
    fun rejectedInstallReturnsNullAndReleasesEveryOldHook() {
        val result = storeHook.runHotReloadTransition(
            oldHandles = oldHandles(),
            attachModule = { events += "attach" },
            readSavedInstanceState = { validState },
            install = { _, _, _ ->
                events += "reject"
                false
            },
        )
        assertNull(result)
        assertReleasedAfter("attach", "reject")
    }

    @Test
    fun attachFailurePropagatesAfterReleasingEveryOldHook() {
        val failure = IllegalStateException("初期化失敗")
        val thrown = assertThrows(IllegalStateException::class.java) {
            storeHook.runHotReloadTransition(
                oldHandles = oldHandles(),
                attachModule = { throw failure },
                readSavedInstanceState = { error("初期化失敗後に保存状態を取得した") },
                install = { _, _, _ -> error("初期化失敗後に登録が実行された") },
            )
        }
        assertSame(failure, thrown)
        assertReleasedAfter()
    }

    @Test
    fun stateReadFailurePropagatesAfterReleasingEveryOldHook() {
        val failure = IllegalStateException("保存状態の取得失敗")
        val thrown = assertThrows(IllegalStateException::class.java) {
            storeHook.runHotReloadTransition(
                oldHandles = oldHandles(),
                attachModule = { events += "attach" },
                readSavedInstanceState = { throw failure },
                install = { _, _, _ -> error("保存状態の取得失敗後に登録が実行された") },
            )
        }
        assertSame(failure, thrown)
        assertReleasedAfter("attach")
    }

    @Test
    fun installFailurePropagatesEvenWhenAnOldHookFailsToUnhook() {
        val failure = IllegalStateException("登録失敗")
        val thrown = assertThrows(IllegalStateException::class.java) {
            storeHook.runHotReloadTransition(
                oldHandles = oldHandles(failingIndex = 1),
                attachModule = { events += "attach" },
                readSavedInstanceState = { validState },
                install = { _, _, _ -> throw failure },
            )
        }
        assertSame(failure, thrown)
        assertReleasedAfter("attach")
    }

    @Test
    fun unhookFailureDoesNotInterruptCleanupOrDiscardSuccessfulInstall() {
        val result = storeHook.runHotReloadTransition(
            oldHandles = oldHandles(failingIndex = 1),
            attachModule = { events += "attach" },
            readSavedInstanceState = { validState },
            install = { _, _, _ -> true },
        )
        assertEquals(STORE, result)
        assertReleasedAfter("attach")
    }

    @Test
    fun releasesOldHooksBetweenInstallCompletionAndReturningThePackage() {
        val result = storeHook.runHotReloadTransition(
            oldHandles = oldHandles(),
            attachModule = { events += "attach" },
            readSavedInstanceState = {
                events += "read"
                validState
            },
            install = { pkg, hostLoader, appInfo ->
                assertEquals(STORE, pkg)
                assertSame(loader, hostLoader)
                assertNull(appInfo)
                events += "installed"
                true
            },
        )
        assertEquals(STORE, result)
        assertReleasedAfter("attach", "read", "installed")
    }

    @Test
    fun rollbackReleasesHooksAndCleanupsOnceInReverseOrder() {
        val tx = HookTransaction()
        tx.addCleanup { events += "guard" }
        tx.addHook(TestHookHandle { events += "first" })
        tx.addCleanup { events += "session" }
        tx.addHook(TestHookHandle { events += "second" })

        tx.rollback()
        tx.rollback()
        assertEquals(listOf("second", "session", "first", "guard"), events)
    }

    @Test
    fun committedHooksSurviveRollbackAndRetirementUntilTheNextGenerationReleasesThem() {
        val tx = HookTransaction()
        tx.addCleanup { events += "rollback" }
        tx.addHook(TestHookHandle { events += "unhook" })
        val handles = tx.commit()
        tx.rollback()
        assertTrue(events.isEmpty())

        val gate = HotReloadGate()
        gate.track()
        gate.addRetireAction { events += "session" }
        gate.addRetireAction { events += "guard" }
        assertFalse(gate.isRetired)
        assertTrue(gate.tryRetire { events += "save" })
        assertTrue(gate.isRetired)
        assertEquals(listOf("save", "guard", "session"), events)

        storeHook.runHotReloadTransition(
            oldHandles = handles,
            attachModule = { events += "attach" },
            readSavedInstanceState = { validState },
            install = { _, _, _ -> true },
        )
        assertEquals(listOf("save", "guard", "session", "attach", "unhook"), events)
    }

    @Test
    fun gateAllowsReentryAndBypassesRetiredCallbacks() {
        val gate = HotReloadGate()
        gate.track()
        val chain = Proxy.newProxyInstance(loader, arrayOf(XposedInterface.Chain::class.java)) { _, method, _ ->
            check(method.name == "proceed" && method.parameterCount == 0)
            events += "proceed"
            null
        } as XposedInterface.Chain

        gate.invoke(chain) {
            gate.invoke(chain) {
                events += "nested"
                assertFalse(gate.tryRetire { events += "unexpected" })
                null
            }
        }
        assertTrue(gate.tryRetire { events += "save" })
        assertNull(gate.invoke(chain) { error("旧世代のコールバックが実行された") })
        assertEquals(listOf("nested", "save", "proceed"), events)
    }

    private fun oldHandles(failingIndex: Int? = null) = List(3) { index ->
        TestHookHandle {
            events += "unhook-$index"
            if (index == failingIndex) error("旧フックの解放失敗")
        }
    }

    private fun assertReleasedAfter(vararg precedingEvents: String) {
        assertEquals(precedingEvents.toList(), events.take(precedingEvents.size))
        // 旧フック同士の順序には依存せず、それぞれの解放が一度ずつ試みられたことを確認する。
        assertEquals(listOf("unhook-0", "unhook-1", "unhook-2"), events.drop(precedingEvents.size).sorted())
    }

    private class TestHookHandle(private val onUnhook: () -> Unit) : XposedInterface.HookHandle {
        override fun unhook() = onUnhook()
        override fun getId(): String? = null
        override fun getExecutable(): Executable = error("テスト対象外")
        override fun replaceHook(hooker: XposedInterface.Hooker): XposedInterface.HookHandle = error("テスト対象外")
    }

    private companion object {
        const val STORE = "com.android.vending"
    }
}
