package dev.slne.surf.api.common.math

import org.spongepowered.math.vector.Vector3d
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VoxelLineTracerTest {

    @Test
    fun `whole line yields the voxels of the KDoc example`() {
        val voxels = voxelsOf(start = Vector3d(0.0, 0.0, 0.0), end = Vector3d(3.0, 2.0, 1.0))

        assertEquals(
            listOf(
                Vector3d(0.0, 0.0, 0.0),
                Vector3d(1.0, 1.0, 0.0),
                Vector3d(2.0, 1.0, 1.0),
                Vector3d(3.0, 2.0, 1.0),
            ),
            voxels,
        )
    }

    @Test
    fun `identical end points yield the single point`() {
        val point = Vector3d(2.5, 64.0, -1.25)

        assertEquals(listOf(point), voxelsOf(start = point, end = point))
    }

    @Test
    fun `fractional x line steps along the dominant axis and ends at the end point`() {
        val voxels = voxelsOf(start = Vector3d(0.5, 0.0, 0.0), end = Vector3d(3.0, 0.0, 0.0))

        assertEquals(
            listOf(
                Vector3d(0.5, 0.0, 0.0),
                Vector3d(1.5, 0.0, 0.0),
                Vector3d(2.5, 0.0, 0.0),
                Vector3d(3.0, 0.0, 0.0),
            ),
            voxels,
        )
    }

    @Test
    fun `fractional lines run from start to end and take one step per started unit`() {
        val lines = listOf(
            Triple(Vector3d(0.5, 64.0, 0.5), Vector3d(10.0, 64.0, 3.0), 11),
            Triple(Vector3d(0.0, 0.25, 0.0), Vector3d(1.0, 7.0, 0.0), 8),
            Triple(Vector3d(0.0, 64.0, 0.25), Vector3d(1.0, 64.0, 7.0), 8),
            Triple(Vector3d(7.75, 3.5, -2.25), Vector3d(-4.0, -0.5, 1.5), 13),
            Triple(Vector3d(0.25, 0.0, 0.0), Vector3d(0.75, 0.0, 0.0), 2),
        )

        for ((start, end, expectedCount) in lines) {
            val voxels = voxelsOf(start = start, end = end)

            assertEquals(start, voxels.first(), "first element of $start to $end")
            assertEquals(end, voxels.last(), "last element of $start to $end")
            assertEquals(expectedCount, voxels.size, "element count of $start to $end")
        }
    }

    @Test
    fun `whole lines are connected and run from start to end`() {
        val start = Vector3d(2.0, 5.0, -1.0)

        for (dx in -3..3) {
            for (dy in -3..3) {
                for (dz in -3..3) {
                    val end = Vector3d(start.x() + dx, start.y() + dy, start.z() + dz)
                    val voxels = voxelsOf(start = start, end = end)
                    val longestDelta = maxOf(abs(dx), abs(dy), abs(dz))

                    assertEquals(start, voxels.first(), "first voxel of $start to $end")
                    assertEquals(end, voxels.last(), "last voxel of $start to $end")
                    assertEquals(longestDelta + 1, voxels.size, "voxel count of $start to $end")
                    assertTrue(
                        voxels.zipWithNext().all { (from, to) -> isAdjacent(from, to) },
                        "voxels of $start to $end are connected: $voxels",
                    )
                }
            }
        }
    }

    @Test
    fun `non finite coordinates are rejected`() {
        val finite = Vector3d(1.0, 2.0, 3.0)
        val nonFinitePoints = NON_FINITE_VALUES.flatMap { value ->
            listOf(
                Vector3d(value, 2.0, 3.0),
                Vector3d(1.0, value, 3.0),
                Vector3d(1.0, 2.0, value),
            )
        }

        for (point in nonFinitePoints) {
            assertFailsWith<IllegalArgumentException>("start $point") {
                VoxelLineTracer.trace(p0 = point, p1 = finite)
            }
            assertFailsWith<IllegalArgumentException>("end $point") {
                VoxelLineTracer.trace(p0 = finite, p1 = point)
            }
        }
    }

    private fun voxelsOf(start: Vector3d, end: Vector3d): List<Vector3d> {
        val voxels = VoxelLineTracer.trace(start, end).take(VOXEL_LIMIT).toList()
        assertTrue(voxels.size < VOXEL_LIMIT, "trace from $start to $end does not end")

        return voxels
    }

    private fun isAdjacent(from: Vector3d, to: Vector3d): Boolean {
        val longestStep = maxOf(
            abs(to.x() - from.x()),
            abs(to.y() - from.y()),
            abs(to.z() - from.z()),
        )

        return longestStep <= 1.0
    }

    private companion object {
        const val VOXEL_LIMIT = 1_000

        val NON_FINITE_VALUES = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
        )
    }
}
