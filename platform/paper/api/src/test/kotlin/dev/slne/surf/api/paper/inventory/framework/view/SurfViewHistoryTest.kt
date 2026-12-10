package dev.slne.surf.api.paper.inventory.framework.view

import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import me.devnatan.inventoryframework.BukkitViewer
import me.devnatan.inventoryframework.ViewConfigBuilder
import me.devnatan.inventoryframework.context.OpenContext
import org.bukkit.entity.Player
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
            every { uniqueId } returns UUID.randomUUID()
        }
        val viewer = mockk<BukkitViewer>(relaxed = true) {
            every { id } returns player.uniqueId.toString()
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
