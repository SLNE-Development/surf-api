package dev.slne.surf.api.paper.server.impl.sidebar

import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.sidebar.SurfGlobalSidebar
import dev.slne.surf.api.paper.sidebar.SurfSidebar
import dev.slne.surf.api.paper.sidebar.SurfSidebarFactory
import dev.slne.surf.api.paper.sidebar.SurfViewerSidebar
import io.mockk.*
import kotlinx.coroutines.CompletableDeferred
import net.kyori.adventure.text.Component
import org.bukkit.Bukkit
import org.bukkit.entity.Player
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.event.server.PluginEnableEvent
import org.bukkit.plugin.Plugin
import org.springframework.beans.factory.getBean
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.util.*
import kotlin.test.*

class SidebarLifecycleTest {

    private val registry = SidebarRegistry()
    private val scoreboards = FakeSidebarScoreboards()
    private val factory = SurfSidebarFactoryImpl(registry, scoreboards)
    private val sidebars = ArrayList<SurfSidebar>()
    private var isPluginEnabled = true

    private val plugin = mockk<Plugin> {
        every { name } returns "sidebar-test"
        every { isEnabled } answers { isPluginEnabled }
    }

    private val player = player()
    private val client = scoreboards.clientOf(player)

    @BeforeTest
    fun mockServerStatics() {
        mockkObject(PacketOperation.Companion)
        every { PacketOperation.start() } answers { FakeSidebarOperation() }
        mockkStatic(Bukkit::class)
        every { Bukkit.isPrimaryThread() } returns true
    }

    @AfterTest
    fun cleanUp() {
        for (sidebar in sidebars) {
            sidebar.close()
        }

        unmockkObject(PacketOperation.Companion)
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `removing a viewer of the second sidebar shows the first again`() {
        val first = viewerSidebar("first")
        val second = viewerSidebar("second")

        first.addViewer(player)
        awaitDisplayed("first")
        second.addViewer(player)
        awaitDisplayed("second")

        second.removeViewer(player)

        awaitDisplayed("first")
    }

    @Test
    fun `closing the second sidebar shows the first again`() {
        val first = viewerSidebar("first")
        val second = viewerSidebar("second")

        first.addViewer(player)
        awaitDisplayed("first")
        second.addViewer(player)
        awaitDisplayed("second")

        second.close()

        awaitDisplayed("first")
    }

    @Test
    fun `closing the first sidebar keeps the second one displayed`() {
        val first = viewerSidebar("first")
        val second = viewerSidebar("second")

        first.addViewer(player)
        awaitDisplayed("first")
        second.addViewer(player)
        awaitDisplayed("second")

        first.close()

        assertStays { assertEquals(text("second"), client.displayedTitle()) }

        second.close()

        assertStays { assertNull(client.displayedTitle()) }
    }

    @Test
    fun `an earlier sidebar that renders late does not cover a later one`() {
        val gate = CompletableDeferred<Unit>()
        val first = sidebars.track(
            factory.createSidebar(plugin) {
                title(text("first"))
                sharedLine {
                    gate.await()
                    text("line")
                }
            },
        )
        val second = viewerSidebar("second")

        first.addViewer(player)
        second.addViewer(player)
        awaitDisplayed("second")

        gate.complete(Unit)
        awaitUntil { client.knows(text("first")) }

        assertStays { assertEquals(text("second"), client.displayedTitle()) }

        second.close()

        awaitDisplayed("first")
    }

    @Test
    fun `a sidebar created before its plugin enables renders once the plugin enables`() {
        isPluginEnabled = false
        val sidebar = viewerSidebar("early")

        sidebar.addViewer(player)

        assertStays { assertNull(client.displayedTitle()) }

        isPluginEnabled = true
        registry.onPluginEnable(PluginEnableEvent(plugin))

        awaitDisplayed("early")
    }

    @Test
    fun `a global sidebar created before its plugin enables shows to players on enable`() {
        every { Bukkit.getOnlinePlayers() } returns listOf(player)
        isPluginEnabled = false
        val sidebar = sidebars.track(
            factory.createGlobalSidebar(plugin) { title(text("global")) },
        )

        assertTrue(sidebar.viewers.isEmpty())

        isPluginEnabled = true
        registry.onPluginEnable(PluginEnableEvent(plugin))

        awaitDisplayed("global")
        assertEquals(listOf(player), sidebar.viewers.toList())
    }

    @Test
    fun `a sidebar built by a bean during context refresh renders once the plugin enables`() {
        every { Bukkit.getOnlinePlayers() } returns listOf(player)
        isPluginEnabled = false

        AnnotationConfigApplicationContext().use { context ->
            context.beanFactory.registerSingleton("factory", factory)
            context.beanFactory.registerSingleton("plugin", plugin)
            context.register(SidebarOwner::class.java)
            context.refresh()

            sidebars.add(context.getBean<SidebarOwner>().sidebar)
            assertStays { assertNull(client.displayedTitle()) }

            isPluginEnabled = true
            registry.onPluginEnable(PluginEnableEvent(plugin))

            awaitDisplayed("owned")
        }
    }

    @Test
    fun `creating a sidebar fails once its plugin is disabled`() {
        registry.onPluginDisable(PluginDisableEvent(plugin))

        assertFailsWith<IllegalStateException> { viewerSidebar("late") }
    }

    @Test
    fun `creating a sidebar works again after its plugin enables again`() {
        registry.onPluginDisable(PluginDisableEvent(plugin))
        registry.onPluginEnable(PluginEnableEvent(plugin))

        val sidebar = viewerSidebar("again")
        sidebar.addViewer(player)

        awaitDisplayed("again")
    }

    @Test
    fun `a reloaded plugin with the same name can create sidebars before it enables`() {
        val previous = NamedPlugin(plugin)
        val reloaded = NamedPlugin(plugin)

        registry.onPluginDisable(PluginDisableEvent(previous))
        isPluginEnabled = false

        val sidebar = sidebars.track(factory.createSidebar(reloaded) { title(text("reloaded")) })

        assertFalse(sidebar.isClosed)
    }

    private fun viewerSidebar(title: String): SurfViewerSidebar {
        return sidebars.track(factory.createSidebar(plugin) { title(text(title)) })
    }

    private fun <T : SurfSidebar> MutableList<SurfSidebar>.track(sidebar: T): T {
        add(sidebar)

        return sidebar
    }

    private fun awaitDisplayed(title: String) {
        awaitUntil { client.displayedTitle() == text(title) }
    }

    private fun awaitUntil(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TIMEOUT_NANOS

        while (!condition()) {
            check(System.nanoTime() < deadline) {
                "Timed out; the client displays ${client.displayedTitle()}"
            }

            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun assertStays(assertion: () -> Unit) {
        val end = System.nanoTime() + SETTLE_NANOS

        do {
            assertion()
            Thread.sleep(POLL_MILLIS)
        } while (System.nanoTime() < end)
    }

    private fun text(content: String): Component {
        return Component.text(content)
    }

    private fun player(): Player {
        return mockk(relaxed = true) {
            every { uniqueId } returns UUID.randomUUID()
            every { isConnected } returns true
            every { name } returns "viewer"
        }
    }

    private companion object {
        const val TIMEOUT_NANOS = 5_000_000_000L
        const val SETTLE_NANOS = 300_000_000L
        const val POLL_MILLIS = 10L
    }
}

/**
 * A plugin that equals every other instance with the same name, as `PluginBase` does.
 */
internal class NamedPlugin(private val delegate: Plugin) : Plugin by delegate {

    override fun equals(other: Any?): Boolean {
        return other is NamedPlugin && other.name == name
    }

    override fun hashCode(): Int {
        return name.hashCode()
    }
}

/**
 * A bean that creates its sidebar in its constructor, so the sidebar exists while the context
 * refreshes.
 */
internal class SidebarOwner(factory: SurfSidebarFactory, plugin: Plugin) {
    val sidebar: SurfGlobalSidebar = factory.createGlobalSidebar(plugin) {
        title(Component.text("owned"))
    }
}
