package dev.slne.surf.api.minestom.inventory.framework.view

import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import me.devnatan.inventoryframework.MinestomViewer
import me.devnatan.inventoryframework.ViewConfigBuilder
import me.devnatan.inventoryframework.context.OpenContext
import net.minestom.server.entity.Player
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class SurfViewHistoryTest {

    private class FirstView : AbstractSurfView("First")

    private class SecondView : AbstractSurfView("Second")

    @Test
    fun `opening a view for one player records it in the navigation history`() {
        val player = mockk<Player>(relaxed = true) {
            every { uuid } returns UUID.randomUUID()
        }
        val viewer = mockk<MinestomViewer>(relaxed = true) {
            every { id } returns player.uuid.toString()
            every { this@mockk.player } returns player
            every { isSwitching } returns false
        }
        val view = FirstView()
        val context = spyk(OpenContext(view, viewer, mapOf(viewer.id to viewer), "data")) {
            every { config } returns ViewConfigBuilder().build()
        }

        view.onOpen(context)
        ViewNavigationHistory.pushForward(
            player,
            ViewNavigationHistory.NavEntry(SecondView::class.java, null),
        )
        val previous = ViewNavigationHistory.popToPrevious(player)

        assertNotNull(previous)
        assertEquals(FirstView::class.java, previous.viewClass)
        assertEquals("data", previous.data)
    }
}
