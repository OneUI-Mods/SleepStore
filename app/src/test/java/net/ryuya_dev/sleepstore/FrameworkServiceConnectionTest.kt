package net.ryuya_dev.sleepstore

import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameworkServiceConnectionTest {
    private val tasks = ArrayDeque<Runnable>()
    private val connections = ServiceConnections<Any, String>(Executor { tasks.add(it) })
    private val published = mutableListOf<String>()

    private fun drain() {
        while (tasks.isNotEmpty()) tasks.removeFirst().run()
    }

    private fun current(): String? {
        var value: String? = "未実行"
        connections.withCurrent { value = it }
        drain()
        return value
    }

    @Test
    fun deathBeforeQueuedBindPreventsStalePublication() {
        val old = Any()
        connections.bind(old, { error("切断済みの接続にアクセスした") }) { published += it }
        connections.died(old)
        assertNull(current())
        assertEquals(emptyList<String>(), published)
    }

    @Test
    fun deathDuringPreferenceLookupAndRebindOnlyPublishTheNewGeneration() {
        val service = Any()
        connections.bind(service, {
            connections.died(service)
            connections.bind(service, { "new" }) { published += it }
            "old"
        }) { published += it }
        drain()
        assertEquals(listOf("new"), published)
        assertEquals("new", current())
    }

    @Test
    fun oldDeathCannotClearNewServiceEvenWhenValuesAreEqual() {
        data class Service(val id: Int)
        val old = Service(1)
        val next = Service(1)
        connections.bind(old, { "old" }) { published += it }
        drain()
        connections.bind(next, { "new" }) { published += it }
        connections.died(old)
        drain()
        connections.died(old)
        assertEquals("new", current())
        assertEquals(listOf("old", "new"), published)
        connections.died(next)
        assertNull(current())
    }

    @Test
    fun queuedResetCannotUseConnectionThatHasAlreadyDied() {
        val service = Any()
        connections.bind(service, { "old" }) { published += it }
        drain()
        var used: String? = "未実行"
        connections.withCurrent { used = it }
        connections.died(service)
        drain()
        assertNull(used)
    }
}
