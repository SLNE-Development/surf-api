@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.visualizer.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import io.papermc.paper.math.FinePosition
import org.jetbrains.annotations.Unmodifiable

/**
 * A visualizer that outlines an area given by its corners, in the world fixed at creation.
 *
 * The outline is the convex hull of the corners seen from above. The X and Z of every corner snap
 * to block coordinates when the outline is traced. A corner with a NaN or infinite coordinate is
 * rejected with an [IllegalArgumentException].
 *
 * Every mutator throws [IllegalStateException] after [close].
 *
 * This API is experimental and subject to change. Use with caution as
 * it may contain bugs or undergo significant modifications in future updates.
 */
@ExperimentalVisualizerApi
interface SurfVisualizerArea : SurfVisualizer {

    /**
     * The corners of the area, as an unmodifiable snapshot.
     *
     * Change them through [addCornerLocation], [removeCornerLocation], [clearCornerLocations] and
     * [setCornerLocations].
     */
    val cornerLocations: @Unmodifiable Set<FinePosition>

    /**
     * Adds a corner to the area.
     *
     * @param location The corner; the visualizer keeps a copy.
     * @throws IllegalArgumentException if a coordinate is NaN or infinite
     * @throws IllegalStateException if the visualizer is closed
     */
    fun addCornerLocation(location: FinePosition)

    /**
     * Removes a corner from the area.
     *
     * @param location The corner to remove.
     * @throws IllegalStateException if the visualizer is closed
     */
    fun removeCornerLocation(location: FinePosition)

    /**
     * Removes every corner of the area.
     *
     * @throws IllegalStateException if the visualizer is closed
     */
    fun clearCornerLocations()

    /**
     * Replaces the corners of the area.
     *
     * @param locations The new corners; the visualizer keeps copies.
     * @throws IllegalArgumentException if a coordinate of a corner is NaN or infinite
     * @throws IllegalStateException if the visualizer is closed
     */
    fun setCornerLocations(locations: Collection<FinePosition>)

    /**
     * The settings of the outline blocks.
     *
     * The getter returns a copy and the setter stores one, so a change to the object changes
     * nothing until it is assigned again. Use [settings] with a lambda to change them in place.
     *
     * @throws IllegalStateException if the visualizer is closed when the setter runs
     */
    var settings: BlockDisplaySettings

    /**
     * Changes the settings of the outline blocks in place.
     *
     * @param consumer The change to apply to the settings.
     * @throws IllegalStateException if the visualizer is closed
     */
    fun settings(consumer: BlockDisplaySettings.() -> Unit)
}
