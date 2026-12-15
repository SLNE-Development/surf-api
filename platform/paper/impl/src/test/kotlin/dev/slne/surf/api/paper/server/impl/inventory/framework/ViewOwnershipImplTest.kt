package dev.slne.surf.api.paper.server.impl.inventory.framework

import dev.slne.surf.api.paper.inventory.framework.view.AbstractSurfView
import io.mockk.*
import me.devnatan.inventoryframework.ViewFrame
import me.devnatan.inventoryframework.context.Context
import org.bukkit.Bukkit
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.plugin.Plugin
import kotlin.test.*

class ViewOwnershipImplTest {

    private class FirstView : AbstractSurfView("First")

    private class SecondView : AbstractSurfView("Second")

    private val viewFrame = ViewFrame.create(mockk<Plugin>(relaxed = true))
    private val ownership = ViewOwnershipImpl(viewFrame)

    private val owner = mockk<Plugin>(relaxed = true)
    private val other = mockk<Plugin>(relaxed = true)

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
    fun `disabling a plugin closes the open contexts of its views and unregisters them`() {
        val (view, context) = openView(FirstView())
        register(view, owner)

        ownership.onPluginDisable(PluginDisableEvent(owner))

        verify(exactly = 1) { context.closeForEveryone() }
        assertFailsWith<IllegalArgumentException> {
            viewFrame.getRegisteredViewByType(FirstView::class.java)
        }
    }

    @Test
    fun `disabling a plugin leaves the views of other plugins open and registered`() {
        val (view, _) = openView(FirstView())
        val (otherView, otherContext) = openView(SecondView())
        register(view, owner)
        register(otherView, other)

        ownership.onPluginDisable(PluginDisableEvent(owner))

        verify(exactly = 0) { otherContext.closeForEveryone() }
        assertSame(otherView, viewFrame.getRegisteredViewByType(SecondView::class.java))
    }

    @Test
    fun `a forgotten view stays open when its plugin is disabled`() {
        val (view, context) = openView(FirstView())
        register(view, owner)

        ownership.forget(view)
        ownership.onPluginDisable(PluginDisableEvent(owner))

        verify(exactly = 0) { context.closeForEveryone() }
        assertSame(view, viewFrame.getRegisteredViewByType(FirstView::class.java))
    }

    private inline fun <reified T : AbstractSurfView> openView(view: T): Pair<T, Context> {
        val spy = spyk(view)
        val context = mockk<Context>(relaxed = true)

        every { spy.iterator() } returns mutableListOf(context).iterator()

        return spy to context
    }

    private fun register(view: AbstractSurfView, plugin: Plugin) {
        viewFrame.with(view)
        ownership.record(view, plugin)
    }
}
