@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import io.papermc.paper.math.FinePosition
import io.papermc.paper.math.Position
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
 * Copies the coordinates into a position that nothing else holds a reference to.
 *
 * A [org.bukkit.Location] is a [FinePosition] too, and its owner can still move it.
 */
internal fun FinePosition.toImmutablePosition(): FinePosition {
    return Position.fine(x(), y(), z())
}

internal fun FinePosition.toVector3d(): Vector3d {
    return Vector3d(x(), y(), z())
}

internal fun Vector3d.toFinePosition(): FinePosition {
    return Position.fine(x(), y(), z())
}

/**
 * Requires every coordinate of the corner to be finite.
 *
 * @throws IllegalArgumentException if a coordinate is NaN or infinite.
 */
internal fun FinePosition.requireFiniteCorner() {
    require(x().isFinite() && y().isFinite() && z().isFinite()) {
        "Corner $this needs finite coordinates."
    }
}

/**
 * Requires every corner to have finite coordinates.
 *
 * @throws IllegalArgumentException if a coordinate of a corner is NaN or infinite.
 */
internal fun Collection<FinePosition>.requireFiniteCorners() {
    for (corner in this) {
        corner.requireFiniteCorner()
    }
}
