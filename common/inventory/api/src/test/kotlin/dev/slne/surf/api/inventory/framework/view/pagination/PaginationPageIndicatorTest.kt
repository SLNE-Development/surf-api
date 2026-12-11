package dev.slne.surf.api.inventory.framework.view.pagination

import dev.slne.surf.api.messages.Colors
import net.kyori.adventure.text.TextComponent
import kotlin.test.Test
import kotlin.test.assertEquals

class PaginationPageIndicatorTest {

    @Test
    fun `the default indicator renders current slash total`() {
        val rendered = PaginationPageIndicator.DEFAULT.render(currentPage = 2, totalPages = 7)

        assertEquals("2/7", (rendered as TextComponent).content())
    }

    @Test
    fun `the default indicator renders white`() {
        val rendered = PaginationPageIndicator.DEFAULT.render(currentPage = 2, totalPages = 7)

        assertEquals(Colors.WHITE, rendered?.color())
    }
}
