package dev.slne.surf.api.inventory.framework.view.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ViewRowsTest {

    @Test
    fun `byRows returns the entry with that row count`() {
        assertEquals(ViewRows.ONE, ViewRows.byRows(1))
        assertEquals(ViewRows.SIX, ViewRows.byRows(6))
    }

    @Test
    fun `byRows rejects a row count outside one to six`() {
        assertFailsWith<IllegalArgumentException> { ViewRows.byRows(0) }
        assertFailsWith<IllegalArgumentException> { ViewRows.byRows(7) }
    }

    @Test
    fun `byRowsOrNull returns null outside one to six`() {
        assertNull(ViewRows.byRowsOrNull(0))
        assertNull(ViewRows.byRowsOrNull(7))
    }
}
