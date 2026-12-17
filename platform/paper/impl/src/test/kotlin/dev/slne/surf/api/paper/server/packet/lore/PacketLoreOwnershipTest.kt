package dev.slne.surf.api.paper.server.packet.lore

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketLoreRegistry
import dev.slne.surf.api.paper.packet.lore.SurfPaperPacketLoreHandler
import dev.slne.surf.api.paper.server.impl.packet.SurfPaperPacketApiImpl
import dev.slne.surf.api.paper.server.spring.PluginInstanceHolder
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.papermc.paper.persistence.PersistentDataContainerView
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import kotlin.test.*

@OptIn(NmsUseWithCaution::class)
class PacketLoreOwnershipTest {

    private val registry = FakePacketLoreRegistry()
    private val ownership = PacketLoreOwnership(registry)
    private val api = SurfPaperPacketApiImpl(registry, ownership)
    private val plugin = plugin("lore-owner")
    private val otherPlugin = plugin("other-owner")

    @BeforeTest
    fun mockServerStatics() {
        mockkStatic(Bukkit::class)
        every { Bukkit.isPrimaryThread() } returns true
    }

    @AfterTest
    fun cleanUp() {
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `a handler of a disabled plugin no longer runs`() {
        val handler = CountingHandler()
        val otherHandler = CountingHandler()
        api.registerPacketLoreListenerGlobal(plugin, handler)
        api.registerPacketLoreListenerGlobal(otherPlugin, otherHandler)

        ownership.onPluginDisable(PluginDisableEvent(plugin))
        registry.dispatch()

        assertEquals(0, handler.calls)
        assertEquals(1, otherHandler.calls)
    }

    @Test
    fun `a handler of a plugin that never enabled no longer runs once the runtime closes it`() {
        val handler = CountingHandler()
        api.registerPacketLoreListenerGlobal(plugin, handler)

        ownership.close(plugin)
        registry.dispatch()

        assertEquals(0, handler.calls)
    }

    @Test
    fun `registering for a disabled plugin is refused`() {
        ownership.onPluginDisable(PluginDisableEvent(plugin))
        val handler = CountingHandler()

        assertFailsWith<IllegalStateException> {
            api.registerPacketLoreListenerGlobal(plugin, handler)
        }
        assertFailsWith<IllegalStateException> {
            api.registerPacketLoreListener(plugin, NamespacedKey("lore", "key"), handler)
        }
        registry.dispatch()

        assertEquals(0, handler.calls)
    }

    @Test
    fun `registering is accepted again once the plugin enables`() {
        ownership.close(plugin)
        ownership.onPluginEnable(PluginEnableEvent(plugin))
        val handler = CountingHandler()

        api.registerPacketLoreListenerGlobal(plugin, handler)
        registry.dispatch()

        assertEquals(1, handler.calls)
    }

    @Test
    fun `closing one plugin leaves the registrations of another untouched`() {
        ownership.close(plugin)
        val handler = CountingHandler()

        api.registerPacketLoreListenerGlobal(otherPlugin, handler)
        registry.dispatch()

        assertEquals(1, handler.calls)
    }

    @Test
    fun `registering through the plugin proxy is refused once the instance is closed`() {
        val holder = PluginInstanceHolder("lore-owner")
        holder.set(plugin)
        val proxy = holder.proxyDefinition().instanceSupplier?.get() as Plugin
        val handler = CountingHandler()

        ownership.close(plugin)

        assertFailsWith<IllegalStateException> {
            api.registerPacketLoreListenerGlobal(proxy, handler)
        }
        registry.dispatch()

        assertEquals(0, handler.calls)
    }

    private fun plugin(pluginName: String): Plugin {
        return mockk {
            every { name } returns pluginName
        }
    }

    private class CountingHandler : SurfPaperPacketLoreHandler {
        var calls = 0

        override fun handleLore(
            loreToDisplay: MutableList<Component>,
            pdc: PersistentDataContainerView,
            itemStack: ItemStack,
        ) {
            calls++
        }
    }

    private class FakePacketLoreRegistry : PacketLoreRegistry {
        private val registrations = ArrayList<Pair<Plugin, SurfPaperPacketLoreHandler>>()

        fun dispatch() {
            for ((_, handler) in registrations) {
                handler.handleLore(ArrayList(), mockk(), mockk())
            }
        }

        override fun register(
            plugin: Plugin,
            identifier: NamespacedKey,
            listener: SurfPaperPacketLoreHandler,
            priority: Short,
        ) {
            registrations.add(plugin to listener)
        }

        override fun register(
            plugin: Plugin,
            listener: SurfPaperPacketLoreHandler,
            priority: Short,
        ) {
            registrations.add(plugin to listener)
        }

        override fun unregister(identifier: NamespacedKey) {
            error("not used by these tests")
        }

        override fun unregister(plugin: Plugin) {
            registrations.removeAll { (owner, _) -> owner === plugin }
        }
    }
}
