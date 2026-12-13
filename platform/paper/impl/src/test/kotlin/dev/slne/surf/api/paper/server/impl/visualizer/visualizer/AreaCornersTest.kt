@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import io.papermc.paper.math.FinePosition
import io.papermc.paper.math.Position
import org.spongepowered.math.vector.Vector3d
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AreaCornersTest {

    @Test
    fun `floorToBlockColumn floors x and z and keeps y`() {
        val corner = Vector3d(1.75, 64.5, -0.25)

        assertEquals(Vector3d(1.0, 64.5, -1.0), corner.floorToBlockColumn())
    }

    @Test
    fun `floorToBlockColumn keeps precision beyond the float and int range`() {
        val corner = Vector3d(3_000_000_000.5, 0.0, -20_000_000.5)

        assertEquals(Vector3d(3_000_000_000.0, 0.0, -20_000_001.0), corner.floorToBlockColumn())
    }

    @Test
    fun `requireFiniteCorner rejects a non finite coordinate`() {
        val nonFiniteCorners = NON_FINITE_VALUES.flatMap { value ->
            listOf(
                Position.fine(value, 2.0, 3.0),
                Position.fine(1.0, value, 3.0),
                Position.fine(1.0, 2.0, value),
            )
        }

        for (corner in nonFiniteCorners) {
            assertFailsWith<IllegalArgumentException>("corner $corner") {
                corner.requireFiniteCorner()
            }
        }
    }

    @Test
    fun `requireFiniteCorner accepts a finite corner`() {
        Position.fine(1.0, -2.5, 3.0e9).requireFiniteCorner()
    }

    @Test
    fun `requireFiniteCorners rejects a collection with one non finite corner`() {
        val corners = listOf(
            Position.fine(0.0, 0.0, 0.0),
            Position.fine(1.0, Double.NaN, 1.0),
        )

        assertFailsWith<IllegalArgumentException> {
            corners.requireFiniteCorners()
        }
    }

    @Test
    fun `requireFiniteCorners accepts finite and empty collections`() {
        listOf(Position.fine(0.0, 0.0, 0.0), Position.fine(1.0, 2.0, 3.0)).requireFiniteCorners()
        emptyList<FinePosition>().requireFiniteCorners()
    }

    private companion object {
        val NON_FINITE_VALUES = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
        )
    }
}
