package dev.slne.surf.api.paper.server.impl.packet

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketLoreRegistry
import io.mockk.*
import org.bukkit.Bukkit
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.plugin.Plugin
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test

@OptIn(NmsUseWithCaution::class)
class PacketLoreDisableListenerTest {

    private val registry = mockk<PacketLoreRegistry>(relaxed = true)
    private val listener = PacketLoreDisableListener(registry)

    @BeforeTest
    fun mockServerStatics() {
        mockkStatic(Bukkit::class)
        every { Bukkit.isPrimaryThread() } returns true
    }

    @AfterTest
    fun restoreServerStatics() {
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `disabling a plugin unregisters its lore handlers`() {
        val plugin = mockk<Plugin>()

        listener.onPluginDisable(PluginDisableEvent(plugin))

        verify(exactly = 1) { registry.unregister(plugin) }
    }
}
