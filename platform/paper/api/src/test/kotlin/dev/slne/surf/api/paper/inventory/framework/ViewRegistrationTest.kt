package dev.slne.surf.api.paper.inventory.framework

import dev.slne.surf.api.paper.inventory.framework.view.AbstractSurfView
import io.mockk.*
import me.devnatan.inventoryframework.ViewFrame
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.java.JavaPlugin
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ViewRegistrationTest {

    private class MenuView : AbstractSurfView("Menu")

    private class OtherMenuView : AbstractSurfView("Other")

    private val viewFrame = spyk(ViewFrame.create(mockk<Plugin>(relaxed = true)))
    private val ownership = mockk<ViewOwnership>(relaxed = true)
    private val owner = mockk<JavaPlugin>(relaxed = true)

    @BeforeEach
    fun routeViewFrame() {
        mockkObject(ViewFrameAccessor.Companion)
        every { ViewFrameAccessor.viewFrame } returns viewFrame
        mockkObject(ViewOwnership.Companion)
        every { ViewOwnership.instance } returns ownership
        mockkStatic(JavaPlugin::class)
        every { JavaPlugin.getProvidingPlugin(any()) } returns owner
    }

    @AfterEach
    fun restoreViewFrame() {
        unmockkStatic(JavaPlugin::class)
        unmockkObject(ViewOwnership.Companion)
        unmockkObject(ViewFrameAccessor.Companion)
    }

    @Test
    fun `registers one instance of each view class`() {
        val menu = MenuView()
        val other = OtherMenuView()

        menu.register()
        other.register()

        assertSame(menu, viewFrame.getRegisteredViewByType(MenuView::class.java))
        assertSame(other, viewFrame.getRegisteredViewByType(OtherMenuView::class.java))
    }

    @Test
    fun `records the plugin that provides the view class as owner`() {
        val menu = MenuView()

        menu.register()

        verify(exactly = 1) { ownership.record(menu, owner) }
        verify(exactly = 1) { JavaPlugin.getProvidingPlugin(MenuView::class.java) }
    }

    @Test
    fun `unregistering a view drops its owner record`() {
        val menu = MenuView()
        menu.register()

        menu.unregister()

        verify(exactly = 1) { ownership.forget(menu) }
    }

    @Test
    fun `does not record an owner for a rejected registration`() {
        MenuView().register()

        assertFailsWith<IllegalStateException> { MenuView().register() }

        verify(exactly = 1) { ownership.record(any(), any()) }
    }

    @Test
    fun `rejects a second instance of a registered view class`() {
        val first = MenuView()
        first.register()

        val failure = assertFailsWith<IllegalStateException> { MenuView().register() }

        assertContains(failure.message.orEmpty(), MenuView::class.java.name)
        assertSame(first, viewFrame.getRegisteredViewByType(MenuView::class.java))
    }

    @Test
    fun `rejects registering the same instance twice`() {
        val menu = MenuView()
        menu.register()

        assertFailsWith<IllegalStateException> { menu.register() }
    }

    @Test
    fun `rejects a registration once the view frame is registered`() {
        every { viewFrame.isRegistered } returns true

        val failure = assertFailsWith<IllegalStateException> { MenuView().register() }

        assertContains(failure.message.orEmpty(), "SurfLifecycle.onLoad")
        assertFailsWith<IllegalArgumentException> {
            viewFrame.getRegisteredViewByType(MenuView::class.java)
        }
    }
}
