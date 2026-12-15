package dev.slne.surf.api.minestom.inventory.framework.view

import dev.slne.surf.api.minestom.inventory.framework.view.container.dsl.ViewContainerModificationContext
import dev.slne.surf.api.minestom.inventory.framework.view.container.dsl.header
import dev.slne.surf.api.minestom.inventory.framework.view.container.dsl.rowText
import dev.slne.surf.api.minestom.inventory.framework.view.container.dsl.rowTextAt
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import me.devnatan.inventoryframework.MinestomViewer
import me.devnatan.inventoryframework.ViewConfigBuilder
import me.devnatan.inventoryframework.context.OpenContext
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.minestom.server.entity.Player
import java.util.*
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class SurfViewContainerDefaultsTest {

    private class StyledView : AbstractSurfView("Plain") {
        context(modificationCtx: ViewContainerModificationContext)
        override fun containerDefaults() {
            header("Shop")
            rowText(2, "Preise")
            rowTextAt(3, 4, "hier")
        }
    }

    private class OutsideRowsView : AbstractSurfView("Plain") {
        context(modificationCtx: ViewContainerModificationContext)
        override fun containerDefaults() {
            rowText(6, "zu weit unten")
        }
    }

    @Test
    fun `a subclass sets the header and row texts without a view ref`() {
        val config = openWith(StyledView())

        val title = PlainTextComponentSerializer.plainText().serialize(config.title())

        assertContains(title, "Shop")
        assertContains(title, "Preise")
        assertContains(title, "hier")
    }

    @Test
    fun `a row text outside the view's rows fails against the view's own settings`() {
        val failure = assertFailsWith<IllegalArgumentException> {
            openWith(OutsideRowsView())
        }

        assertContains(failure.message.orEmpty(), "Row 6")
    }

    private fun openWith(view: AbstractSurfView): ViewConfigBuilder {
        val player = mockk<Player>(relaxed = true) {
            every { uuid } returns UUID.randomUUID()
        }
        val viewer = mockk<MinestomViewer>(relaxed = true) {
            every { id } returns player.uuid.toString()
            every { this@mockk.player } returns player
            every { isSwitching } returns false
        }
        val builder = ViewConfigBuilder()
        val context = spyk(OpenContext(view, viewer, mapOf(viewer.id to viewer), null)) {
            every { config } returns ViewConfigBuilder().build()
            every { modifyConfig() } returns builder
        }

        view.onOpen(context)

        return builder
    }

    private fun ViewConfigBuilder.title(): Component {
        return build().title as Component
    }
}
