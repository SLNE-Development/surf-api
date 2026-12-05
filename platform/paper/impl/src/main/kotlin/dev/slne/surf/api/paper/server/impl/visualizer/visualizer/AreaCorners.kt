package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import org.spongepowered.math.vector.Vector3d
import kotlin.math.floor

/**
 * Snaps X and Z to block coordinates and keeps Y.
 *
 * Floors on doubles: `Vector3d.floor()` converts through `int`/`float` and loses precision beyond
 * 16,777,216.
 */
internal fun Vector3d.floorToBlockColumn(): Vector3d {
    return Vector3d(floor(x()), y(), floor(z()))
}

/**
 * Requires every coordinate of the corner to be finite.
 *
 * @throws IllegalArgumentException if a coordinate is NaN or infinite.
 */
internal fun Vector3d.requireFiniteCorner() {
    require(x().isFinite() && y().isFinite() && z().isFinite()) {
        "Corner $this needs finite coordinates."
    }
}

/**
 * Requires every corner to have finite coordinates.
 *
 * @throws IllegalArgumentException if a coordinate of a corner is NaN or infinite.
 */
internal fun Collection<Vector3d>.requireFiniteCorners() {
    for (corner in this) {
        corner.requireFiniteCorner()
    }
}
