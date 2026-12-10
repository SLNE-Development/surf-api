package dev.slne.surf.api.minestom.inventory.framework

import dev.slne.surf.api.minestom.inventory.framework.view.AbstractSurfView
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.spyk
import io.mockk.unmockkObject
import me.devnatan.inventoryframework.ViewFrame
import net.minestom.server.event.EventNode
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class ViewRegistrationTest {

    private class MenuView : AbstractSurfView("Menu")

    private class OtherMenuView : AbstractSurfView("Other")

    private val viewFrame = spyk(ViewFrame.create(EventNode.all("view-registration-test")))

    @BeforeEach
    fun routeViewFrame() {
        mockkObject(ViewFrameAccessor.Companion)
        every { ViewFrameAccessor.viewFrame } returns viewFrame
    }

    @AfterEach
    fun restoreViewFrame() {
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
