package dev.slne.surf.api.paper.event

import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.bukkit.Server
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.plugin.EventExecutor
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.PluginManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ListenerExtensionTest {

    private val pluginManager = mockk<PluginManager>(relaxed = true)
    private val server = mockk<Server> {
        every { pluginManager } returns this@ListenerExtensionTest.pluginManager
    }
    private val plugin = mockk<Plugin> {
        every { server } returns this@ListenerExtensionTest.server
    }

    @Test
    fun `listen registers the listener under the plugin it is called on`() {
        val received = ArrayList<ProbeEvent>()
        val executor = slot<EventExecutor>()

        val listener = plugin.listen<ProbeEvent>(priority = EventPriority.LOW) {
            received.add(this)
        }

        verify(exactly = 1) {
            pluginManager.registerEvent(
                ProbeEvent::class.java,
                listener,
                EventPriority.LOW,
                capture(executor),
                plugin,
                false,
            )
        }
        val event = ProbeEvent()
        executor.captured.execute(listener, event)
        assertEquals(listOf(event), received)
    }

    @Test
    fun `the registered executor ignores an event of another class`() {
        val received = ArrayList<ProbeEvent>()
        val executor = slot<EventExecutor>()
        val listener = plugin.listen<ProbeEvent> { received.add(this) }
        verify { pluginManager.registerEvent(any(), any(), any(), capture(executor), any(), any()) }

        executor.captured.execute(listener, OtherEvent())

        assertTrue(received.isEmpty())
    }

    @Test
    fun `listen without registration leaves the plugin manager untouched`() {
        plugin.listen<ProbeEvent>(register = false) { }

        verify(exactly = 0) {
            pluginManager.registerEvent(any(), any(), any(), any(), any(), any())
        }
    }

    class ProbeEvent : Event() {

        override fun getHandlers(): HandlerList = handlerList

        companion object {
            private val handlerList = HandlerList()

            @JvmStatic
            fun getHandlerList(): HandlerList = handlerList
        }
    }

    class OtherEvent : Event() {

        override fun getHandlers(): HandlerList = handlerList

        companion object {
            private val handlerList = HandlerList()

            @JvmStatic
            fun getHandlerList(): HandlerList = handlerList
        }
    }
}
