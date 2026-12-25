package net.ryuya_dev.sleepstore

import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ComponentInfo
import android.content.pm.PackageInfo
import android.content.pm.ProviderInfo
import android.content.pm.ServiceInfo
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** ローカル単体試験用の Android スタブはコンストラクタが例外を投げるため、検査する公開フィールドだけを用意する。 */
internal inline fun <reified T> androidRecord(): T {
    val type = Class.forName("sun.misc.Unsafe")
    val allocator = type.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
    return type.getMethod("allocateInstance", Class::class.java).invoke(allocator, T::class.java) as T
}

class StoreHookReadTest {
    @Test
    fun replacesAllSamePackageReferencesWithoutChangingComponentFlags() {
        val original = androidRecord<ApplicationInfo>().apply { packageName = "sample"; enabled = false }
        val adjusted = androidRecord<ApplicationInfo>().apply { packageName = "sample"; enabled = true }
        fun <T : ComponentInfo> T.prepare(name: String, active: Boolean) = apply {
            packageName = name
            applicationInfo = original
            enabled = active
        }
        val activity = androidRecord<ActivityInfo>().prepare("sample", false)
        val receiver = androidRecord<ActivityInfo>().prepare("sample", true)
        val service = androidRecord<ServiceInfo>().prepare("sample", false)
        val provider = androidRecord<ProviderInfo>().prepare("sample", true)
        val foreign = androidRecord<ActivityInfo>().prepare("other", false)
        val copy = androidRecord<PackageInfo>().apply {
            packageName = "sample"
            applicationInfo = original
            activities = arrayOf(activity, foreign)
            receivers = arrayOf(receiver)
            services = arrayOf(service)
            providers = arrayOf(provider)
        }

        StoreHook.syncApplicationInfo(copy, adjusted)
        assertSame(adjusted, copy.applicationInfo)
        for (component in listOf(activity, receiver, service, provider)) {
            assertSame(adjusted, component.applicationInfo)
        }
        assertFalse(activity.enabled)
        assertFalse(service.enabled)
        assertTrue(receiver.enabled)
        assertTrue(provider.enabled)
        assertSame(original, foreign.applicationInfo)
        assertFalse(original.enabled)
    }

    @Test
    fun unchangedListsKeepIdentityAndFirstChangeCopiesThePrefixOnce() {
        val first = Any()
        val old = Any()
        val replacement = Any()
        val items = listOf(first, null, old, old)
        assertSame(items, StoreHook.mapChanged(items) { it })
        var visits = 0
        val changed = StoreHook.mapChanged(items) {
            visits++
            if (it === old) replacement else it
        }
        assertNotSame(items, changed)
        assertEquals(items.size, visits)
        assertEquals(listOf(first, null, replacement, replacement), changed)
        assertSame(old, items[2])
    }

    @Test
    fun autoDisableIsQueriedOnlyForStateFour() {
        for (state in 0..3) {
            assertEquals(state, StoreHook.visibleState(state) { error("余分な自動無効化照会") })
        }
        assertEquals(4, StoreHook.visibleState(4) { false })
        assertEquals(0, StoreHook.visibleState(4) { true })
    }

    @Test
    fun processNamesDoNotCollideOrEscapeTheDirectory() {
        val name = StoreHook.diagnosticFileName("sample:background")
        assertNotEquals(name, StoreHook.diagnosticFileName("sample_background"))
        assertNotEquals(name, StoreHook.diagnosticFileName("sample"))
        assertFalse(StoreHook.diagnosticFileName("sample/a").contains('/'))
    }

    private fun chain(
        args: List<Any?> = emptyList(),
        proceed: (Array<*>?) -> Any?,
    ): XposedInterface.Chain = Proxy.newProxyInstance(
        javaClass.classLoader,
        arrayOf(XposedInterface.Chain::class.java),
    ) { _, method, arguments ->
        when (method.name) {
            "getArgs" -> args
            "proceed" -> proceed(arguments?.firstOrNull() as? Array<*>)
            else -> error("想定外のメソッド ${method.name}")
        }
    } as XposedInterface.Chain

    @Test
    fun readProceedsWithoutAnArgumentArrayAndPropagatesExceptions() {
        val source = Any()
        val read = chain { arguments ->
            check(arguments == null)
            source
        }
        assertSame(source, ModernHook.read(read) { it })
        val failure = IllegalStateException("読み取り失敗")
        val thrown = assertThrows(IllegalStateException::class.java) {
            ModernHook.read(chain { throw failure }) { error("変換を実行した") }
        }
        assertSame(failure, thrown)
    }

    @Test
    fun onlySessionReplacementCopiesArguments() {
        val args = listOf("old", "package", null, 10)
        val create = chain(args) { arguments -> arguments!!.toList() }
        assertEquals(listOf("new", "package", null, 10), ModernHook.replaceSession(create, "new"))
        assertEquals("old", args.first())
    }

    @Test
    fun nestedReadOfAnotherUserIsIndependent() {
        val scope = StoreHook.ReadScope()
        val outer = chain(listOf("target", 0)) { 4 }
        val inner = chain(listOf("target", 10)) { 4 }
        val result = scope.intercept(StoreHook.Operation.STATE, outer) {
            scope.intercept(StoreHook.Operation.STATE, inner) { 0 }
        }
        assertEquals(0, result)
    }

    @Test
    fun outerAndBinderReadsShareOneDecisionAndRestoreScopeAfterFailure() {
        val scope = StoreHook.ReadScope()
        val args = listOf("target", 0)
        var queries = 0
        val binder = chain(args) { 4 }
        fun read(current: XposedInterface.Chain): Any? =
            scope.intercept(StoreHook.Operation.STATE, current) {
                ModernHook.read(current) { state ->
                    StoreHook.visibleState(state as Int) { queries++; true }
                }
            }
        val outer = chain(args) { read(binder) }
        assertEquals(0, read(outer))
        assertEquals(1, queries)
        assertEquals(4, scope.raw { read(outer) })
        assertEquals(1, queries)
        assertThrows(IllegalStateException::class.java) { read(chain(args) { error("失敗") }) }
        assertEquals(0, read(binder))
        assertEquals(2, queries)
    }
}
