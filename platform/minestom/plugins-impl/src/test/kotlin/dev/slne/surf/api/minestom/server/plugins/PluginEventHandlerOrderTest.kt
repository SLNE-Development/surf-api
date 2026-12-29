package dev.slne.surf.api.minestom.server.plugins

import dev.slne.minestom.fixtures.disableorder.DisableOrderPlugin
import dev.slne.surf.api.core.server.impl.event.SurfEventBusImpl
import dev.slne.surf.api.minestom.plugin.PluginMeta
import dev.slne.surf.api.minestom.server.impl.command.surf.MinestomCommandRegistrar
import dev.slne.surf.api.minestom.server.plugins.impl.PluginCandidate
import dev.slne.surf.api.minestom.server.plugins.impl.PluginManagerImpl
import dev.slne.surf.api.spring.SurfContexts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import net.minestom.server.event.EventNode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import org.springframework.context.support.registerBean
import java.nio.file.Path

/**
 * Checks that the plugin manager unregisters a plugin's event handler beans before it runs the
 * plugin's disable hooks.
 */
class PluginEventHandlerOrderTest {

    private lateinit var root: AnnotationConfigApplicationContext

    @BeforeEach
    fun installRoot() {
        DisableOrderPlugin.handled.clear()
        DisableOrderPlugin.hooks.clear()
        DisableOrderPlugin.failEnable = false

        root = AnnotationConfigApplicationContext()
        root.registerBean<SurfEventBusImpl>()
        root.refresh()
        SurfContexts.install(root)
    }

    @AfterEach
    fun uninstallRoot() {
        SurfContexts.uninstall()
        root.close()
    }

    @Test
    fun `an event fired by a disable hook reaches no event handler bean`(@TempDir directory: Path) {
        val manager = manager(directory)

        try {
            assertEquals(emptyMap<String, String>(), manager.load(listOf(candidate())))
            assertEquals(emptyMap<String, String>(), manager.enable())
        } finally {
            manager.disableAll()
        }

        assertEquals(listOf("enable", "disable"), DisableOrderPlugin.hooks)
        assertEquals(listOf("enable"), DisableOrderPlugin.handled)
    }

    @Test
    fun `a plugin whose enable fails is disabled without its handler beans receiving events`(
        @TempDir directory: Path,
    ) {
        DisableOrderPlugin.failEnable = true
        val manager = manager(directory)

        try {
            assertEquals(emptyMap<String, String>(), manager.load(listOf(candidate())))
            assertEquals(setOf("disable-order"), manager.enable().keys)
        } finally {
            manager.disableAll()
        }

        assertEquals(listOf("enable", "disable"), DisableOrderPlugin.hooks)
        assertEquals(listOf("enable"), DisableOrderPlugin.handled)
    }

    private fun manager(directory: Path): PluginManagerImpl {
        return PluginManagerImpl(
            directory,
            EventNode.all("test"),
            PluginEventHandlerOrderTest::class.java.classLoader,
            root,
            MinestomCommandRegistrar(CoroutineScope(Dispatchers.Default)),
        )
    }

    private fun candidate(): PluginCandidate {
        val meta = PluginMeta("disable-order", DisableOrderPlugin::class.java.name)

        return PluginCandidate(meta, jar = null)
    }
}
