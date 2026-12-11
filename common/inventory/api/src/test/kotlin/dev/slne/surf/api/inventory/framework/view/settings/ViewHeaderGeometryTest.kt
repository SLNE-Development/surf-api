package dev.slne.surf.api.inventory.framework.view.settings

import dev.slne.surf.api.inventory.framework.view.settings.align.TextAlignmentOptions
import kotlin.test.Test
import kotlin.test.assertEquals

class ViewHeaderGeometryTest {

    @Test
    fun `title options span the full inventory width`() {
        assertEquals(
            TextAlignmentOptions(leftShift = -8, padding = 0, containerWidth = 176),
            ViewHeaderGeometry.DEFAULT.titleOptions(),
        )
    }

    @Test
    fun `column span options span the slots of the columns`() {
        assertEquals(
            TextAlignmentOptions(leftShift = 35, padding = 1, containerWidth = 54),
            ViewHeaderGeometry.DEFAULT.columnSpanOptions(2..4),
        )
    }
}
