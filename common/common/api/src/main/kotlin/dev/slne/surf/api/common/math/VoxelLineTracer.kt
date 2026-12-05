package dev.slne.surf.api.common.math

import org.spongepowered.math.vector.Vector3d
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sign

/**
 * Traces Bresenham-style lines between two 3D points.
 */
object VoxelLineTracer {

    /**
     * Traces a Bresenham-style line from [p0] to [p1].
     *
     * Starts at [p0], advances one unit per element along the axis with the longest delta, and
     * ends with [p1]: `ceil(longest delta) + 1` elements. With whole coordinates every element is
     * a voxel and consecutive elements are adjacent; with fractional coordinates the elements are
     * off-grid and the final step can exceed one unit.
     *
     * Example:
     * ```kotlin
     * val start = Vector3d(0.0, 0.0, 0.0)
     * val end = Vector3d(3.0, 2.0, 1.0)
     * val voxels = VoxelLineTracer.trace(start, end).toList()
     * // Returns: [(0,0,0), (1,1,0), (2,1,1), (3,2,1)]
     * ```
     *
     * @param p0 The starting point of the line.
     * @param p1 The ending point of the line.
     * @return A lazy sequence from [p0] to [p1].
     * @throws IllegalArgumentException if a coordinate of [p0] or [p1] is not finite.
     */
    fun trace(p0: Vector3d, p1: Vector3d): Sequence<Vector3d> {
        require(p0.hasFiniteCoordinates() && p1.hasFiniteCoordinates()) { "Both end points need finite coordinates." }

        return sequence {
            var x = p0.x();
            var y = p0.y();
            var z = p0.z()
            val dx = abs(p1.x() - x);
            val sx = sign(p1.x() - x)
            val dy = abs(p1.y() - y);
            val sy = sign(p1.y() - y)
            val dz = abs(p1.z() - z);
            val sz = sign(p1.z() - z)

            if (dx >= dy && dx >= dz) {
                var errY = 2 * dy - dx
                var errZ = 2 * dz - dx

                repeat(ceil(dx).toInt()) {
                    yield(Vector3d(x, y, z))

                    if (errY >= 0) {
                        y += sy; errY -= 2 * dx
                    }

                    if (errZ >= 0) {
                        z += sz; errZ -= 2 * dx
                    }

                    errY += 2 * dy; errZ += 2 * dz; x += sx
                }
            } else if (dy >= dx && dy >= dz) {
                var errX = 2 * dx - dy
                var errZ = 2 * dz - dy

                repeat(ceil(dy).toInt()) {
                    yield(Vector3d(x, y, z))

                    if (errX >= 0) {
                        x += sx; errX -= 2 * dy
                    }

                    if (errZ >= 0) {
                        z += sz; errZ -= 2 * dy
                    }

                    errX += 2 * dx; errZ += 2 * dz; y += sy
                }
            } else {
                var errX = 2 * dx - dz
                var errY = 2 * dy - dz

                repeat(ceil(dz).toInt()) {
                    yield(Vector3d(x, y, z))

                    if (errX >= 0) {
                        x += sx; errX -= 2 * dz
                    }

                    if (errY >= 0) {
                        y += sy; errY -= 2 * dz
                    }

                    errX += 2 * dx; errY += 2 * dy; z += sz
                }
            }

            yield(p1)
        }
    }

    private fun Vector3d.hasFiniteCoordinates(): Boolean {
        return x().isFinite() && y().isFinite() && z().isFinite()
    }
}
