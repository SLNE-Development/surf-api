package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import org.bukkit.util.BoundingBox
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PortalBoundsTest {

    private val bounds = BoundingBox(0.0, 0.0, 0.0, 16.0, 16.0, 16.0)

    @Test
    fun `a missing box contains every column`() {
        val box: BoundingBox? = null

        assertTrue(box.containsBlockColumn(x = Int.MIN_VALUE, z = Int.MAX_VALUE))
    }

    @Test
    fun `the minimum edge is inside`() {
        assertTrue(bounds.containsBlockColumn(x = 0, z = 0))
    }

    @Test
    fun `the maximum edge is outside`() {
        assertFalse(bounds.containsBlockColumn(x = 16, z = 0))
        assertFalse(bounds.containsBlockColumn(x = 0, z = 16))
    }

    @Test
    fun `the last column before the maximum is inside`() {
        assertTrue(bounds.containsBlockColumn(x = 15, z = 15))
    }

    @Test
    fun `a column below the minimum is outside`() {
        assertFalse(bounds.containsBlockColumn(x = -1, z = 0))
        assertFalse(bounds.containsBlockColumn(x = 0, z = -1))
    }

    @Test
    fun `the Y extent is ignored`() {
        val flat = BoundingBox(0.0, 64.0, 0.0, 16.0, 64.0, 16.0)

        assertTrue(flat.containsBlockColumn(x = 8, z = 8))
    }
}
