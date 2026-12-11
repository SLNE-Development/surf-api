package dev.slne.surf.api.paper.server.spring

import dev.slne.surf.api.paper.server.spring.fixture.manual.ManualSingleListener
import dev.slne.surf.api.paper.server.spring.fixture.mixed.FixtureEvent
import dev.slne.surf.api.paper.server.spring.fixture.mixed.FixturePlainListener
import dev.slne.surf.api.paper.server.spring.fixture.mixed.FixtureSingleListener
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.bukkit.Server
import org.bukkit.event.EventPriority
import org.bukkit.plugin.EventExecutor
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.PluginManager
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import kotlin.test.Test
import kotlin.test.assertEquals

class BukkitListenerBeansTest {

    private val pluginManager = mockk<PluginManager>(relaxed = true)
    private val server = mockk<Server> {
        every { pluginManager } returns this@BukkitListenerBeansTest.pluginManager
    }
    private val plugin = mockk<Plugin> {
        every { server } returns this@BukkitListenerBeansTest.server
    }

    @Test
    fun `a SingleListener bean is registered with its event class and receives its event`() {
        listenerContext(FixtureSingleListener::class.java.packageName).use { context ->
            val executor = slot<EventExecutor>()

            BukkitListenerBeans.register(context, plugin)

            val listener = context.getBean<FixtureSingleListener>()
            verify(exactly = 1) {
                pluginManager.registerEvent(
                    FixtureEvent::class.java,
                    listener,
                    EventPriority.HIGH,
                    capture(executor),
                    plugin,
                    true,
                )
            }
            val event = FixtureEvent()
            executor.captured.execute(listener, event)
            assertEquals(listOf(event), listener.received)
        }
    }

    @Test
    fun `a SingleListener bean is not handed to registerEvents`() {
        listenerContext(FixtureSingleListener::class.java.packageName).use { context ->
            BukkitListenerBeans.register(context, plugin)

            verify(exactly = 0) {
                pluginManager.registerEvents(context.getBean<FixtureSingleListener>(), plugin)
            }
        }
    }

    @Test
    fun `a plain Listener bean is still registered with registerEvents`() {
        listenerContext(FixturePlainListener::class.java.packageName).use { context ->
            BukkitListenerBeans.register(context, plugin)

            verify(exactly = 1) {
                pluginManager.registerEvents(context.getBean<FixturePlainListener>(), plugin)
            }
        }
    }

    @Test
    fun `a SingleListener bean marked for manual registration is left alone`() {
        listenerContext(ManualSingleListener::class.java.packageName).use { context ->
            BukkitListenerBeans.register(context, plugin)

            verify(exactly = 0) {
                pluginManager.registerEvent(any(), any(), any(), any(), any(), any())
            }
            verify(exactly = 0) { pluginManager.registerEvents(any(), any()) }
        }
    }

    private fun listenerContext(basePackage: String): AnnotationConfigApplicationContext {
        val context = AnnotationConfigApplicationContext()
        context.scan(basePackage)
        context.refresh()

        return context
    }
}
