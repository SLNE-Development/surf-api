package dev.slne.surf.api.inventory.framework.view.settings

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextDecoration
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewFontMetricsTest {

    @Test
    fun `vanilla measures each glyph with its own advance`() {
        assertEquals(24, ViewFontMetrics.VANILLA.measure(Component.text("Shop")))
        assertEquals(8, ViewFontMetrics.VANILLA.measure(Component.text("ill")))
        assertEquals(16, ViewFontMetrics.VANILLA.measure(Component.text("A B")))
    }

    @Test
    fun `bold adds one pixel per glyph`() {
        val shop = Component.text("Shop")

        assertEquals(28, ViewFontMetrics.VANILLA.measure(shop, bold = true))
        assertEquals(28, ViewFontMetrics.VANILLA.measure(shop.decorate(TextDecoration.BOLD)))
    }

    @Test
    fun `menu font measures eight pixels per glyph after uppercasing`() {
        assertEquals(32, ViewFontMetrics.SURF_MENU.measure(Component.text("Shop")))
        assertEquals(16, ViewFontMetrics.SURF_MENU.measure(Component.text("ß")))
    }

    @Test
    fun `menu font renders a space as a shift`() {
        assertEquals(19, ViewFontMetrics.SURF_MENU.measure(Component.text("A B")))
    }

    @Test
    fun `a bold child is measured bold and its siblings are not`() {
        val boldChild = Component.text("BC").decorate(TextDecoration.BOLD)
        val component = Component.text("A").append(boldChild)

        assertEquals(20, ViewFontMetrics.VANILLA.measure(component))
        assertEquals(26, ViewFontMetrics.SURF_MENU.measure(component))
    }

    @Test
    fun `an appended child adds its own width`() {
        val component = Component.text("Shop").append(Component.text("ill"))

        assertEquals(32, ViewFontMetrics.VANILLA.measure(component))
        assertEquals(56, ViewFontMetrics.SURF_MENU.measure(component))
    }

    @Test
    fun `a translatable component is measured on its fallback and left untransformed`() {
        val component = Component.translatable("surf.menu.title", "Shop")

        assertEquals(24, ViewFontMetrics.VANILLA.measure(component))
        assertEquals(36, ViewFontMetrics.SURF_MENU.measure(component))
    }
}
