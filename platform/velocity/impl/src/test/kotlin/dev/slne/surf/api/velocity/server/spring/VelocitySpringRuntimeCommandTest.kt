package dev.slne.surf.api.velocity.server.spring

import com.velocitypowered.api.plugin.PluginContainer
import com.velocitypowered.api.plugin.PluginDescription
import com.velocitypowered.api.plugin.PluginManager
import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.proxy.command.VelocityCommandManager
import commandbeans.CommandBeanPlugin
import dev.slne.surf.api.core.server.impl.event.SurfEventBusImpl
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.velocity.server.command.VelocityCommandRegistrar
import dev.slne.surf.api.velocity.server.command.velocityCommandLabels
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VelocitySpringRuntimeCommandTest {

    private val root = AnnotationConfigApplicationContext()
    private val pluginsDirectory = createTempDirectory("surf-velocity-plugins")
    private val pluginManager = mockk<PluginManager>(relaxed = true)
    private val commandManager = VelocityCommandManager(mockk(relaxed = true), pluginManager)
    private val server = mockk<ProxyServer>(relaxed = true)
    private lateinit var runtime: VelocitySpringRuntime

    @BeforeEach
    fun setUp() {
        CommandBeanPlugin.failEnable = false

        every { server.pluginManager } returns pluginManager
        every { server.commandManager } returns commandManager

        root.beanFactory.registerSingleton("surfProxyServer", server)
        root.registerBean<SurfEventBusImpl>()
        root.registerBean<VelocityCommandRegistrar>()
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
    fun `a command bean is registered when its plugin enabled`() = runBlocking {
        loadPlugin()
        assertFalse(commandManager.hasCommand("ping"))

        runtime.enablePlugins()

        assertTrue(commandManager.hasCommand("ping"))
    }

    @Test
    fun `a plugin whose enable failed registers no command`() = runBlocking {
        CommandBeanPlugin.failEnable = true
        loadPlugin()

        runtime.enablePlugins()

        assertFalse(commandManager.hasCommand("ping"))
    }

    private fun loadPlugin() {
        val plugin = CommandBeanPlugin()
        val container = container()
        every { pluginManager.fromInstance(plugin) } returns Optional.of(container)

        runtime.load(plugin, container)
    }

    private fun container(): PluginContainer {
        val description = mockk<PluginDescription> {
            every { id } returns "command-beans"
            every { dependencies } returns emptyList()
            every { providedIds } returns emptySet()
        }

        return mockk { every { this@mockk.description } returns description }
    }
}
