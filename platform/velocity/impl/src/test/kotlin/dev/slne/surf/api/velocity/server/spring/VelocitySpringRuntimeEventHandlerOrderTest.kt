package dev.slne.surf.api.velocity.server.spring

import com.velocitypowered.api.plugin.PluginContainer
import com.velocitypowered.api.plugin.PluginDescription
import com.velocitypowered.api.plugin.PluginManager
import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.core.server.impl.event.SurfEventBusImpl
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.velocity.server.command.velocityCommandLabels
import disableorder.DisableOrderPlugin
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.registerBean
import java.util.*
import kotlin.io.path.createTempDirectory
import kotlin.test.assertEquals

/**
 * Checks that the runtime unregisters a plugin's event handler beans before it runs the plugin's
 * disable hooks.
 */
class VelocitySpringRuntimeEventHandlerOrderTest {

    private val root = AnnotationConfigApplicationContext()
    private val pluginsDirectory = createTempDirectory("surf-velocity-plugins")
    private val pluginManager = mockk<PluginManager>(relaxed = true)
    private val server = mockk<ProxyServer>(relaxed = true)
    private lateinit var runtime: VelocitySpringRuntime

    @BeforeEach
    fun setUp() {
        DisableOrderPlugin.handled.clear()
        DisableOrderPlugin.hooks.clear()
        DisableOrderPlugin.failEnable = false

        every { server.pluginManager } returns pluginManager

        root.registerBean<SurfEventBusImpl>()
        root.refresh()
        SurfContexts.install(root)
        runtime = VelocitySpringRuntime(server, root, pluginsDirectory, velocityCommandLabels())
    }

    @AfterEach
    fun tearDown() {
        runtime.closePlugins()
        SurfContexts.uninstall()
        root.close()
        pluginsDirectory.toFile().deleteRecursively()
    }

    @Test
    fun `an event fired by a disable hook reaches no event handler bean`() = runBlocking {
        loadPlugin()

        runtime.enablePlugins()
        runtime.disablePlugins()

        assertEquals(listOf("enable", "disable"), DisableOrderPlugin.hooks)
        assertEquals(listOf("enable"), DisableOrderPlugin.handled)
    }

    @Test
    fun `a failed enable disables the plugin without handler beans seeing events`() = runBlocking {
        DisableOrderPlugin.failEnable = true
        loadPlugin()

        runtime.enablePlugins()

        assertEquals(listOf("enable", "disable"), DisableOrderPlugin.hooks)
        assertEquals(listOf("enable"), DisableOrderPlugin.handled)
    }

    private fun loadPlugin() {
        val plugin = DisableOrderPlugin()
        val container = container("disable-order")
        every { pluginManager.fromInstance(plugin) } returns Optional.of(container)

        runtime.load(plugin, container)
    }

    private fun container(id: String): PluginContainer {
        val description = mockk<PluginDescription>()
        every { description.id } returns id
        every { description.dependencies } returns emptyList()
        every { description.providedIds } returns emptySet()

        val container = mockk<PluginContainer>()
        every { container.description } returns description

        return container
    }
}
