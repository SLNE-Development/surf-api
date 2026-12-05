package dev.slne.surf.api.common.math

import org.spongepowered.math.vector.Vector3d
import kotlin.test.Test
import kotlin.test.assertTrue

class FR0001ReproTest {

    @Test
    fun `x dominant line with fractional delta ends`() {
        val voxelCount = voxelCountOf(Vector3d(0.5, 64.0, 0.5), Vector3d(10.0, 64.0, 3.0))

        assertEnds(voxelCount)
    }

    @Test
    fun `y dominant line with fractional delta ends`() {
        val voxelCount = voxelCountOf(Vector3d(0.0, 0.25, 0.0), Vector3d(1.0, 7.0, 0.0))

        assertEnds(voxelCount)
    }

    @Test
    fun `z dominant line with fractional delta ends`() {
        val voxelCount = voxelCountOf(Vector3d(0.0, 64.0, 0.25), Vector3d(1.0, 64.0, 7.0))

        assertEnds(voxelCount)
    }

    private fun voxelCountOf(start: Vector3d, end: Vector3d): Int {
        return VoxelLineTracer.trace(start, end).take(VOXEL_LIMIT).count()
    }

    private fun assertEnds(voxelCount: Int) {
        assertTrue(
            voxelCount < VOXEL_LIMIT,
            "trace yielded $voxelCount voxels and was still running; the sequence never ends",
        )
    }

    private companion object {
        const val VOXEL_LIMIT = 1_000
    }
}
