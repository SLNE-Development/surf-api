@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.visualizer.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import io.papermc.paper.math.FinePosition
import org.jetbrains.annotations.UnmodifiableView

/**
 * A visualizer that shows a block display at each of several positions of one world, fixed at
 * creation.
 *
 * Positions and settings are copied when they are added: a later change to a passed
 * [org.bukkit.Location] or [BlockDisplaySettings] does not reach the visualizer.
 *
 * This interface is part of an experimental API and may be subject to changes in the
 * future.
 */
@ExperimentalVisualizerApi
interface SurfVisualizerMultipleLocations : SurfVisualizer {
    /**
     * The positions of the visualizer, as an unmodifiable snapshot.
     *
     * Change them through the add and remove functions.
     */
    val visualLocations: @UnmodifiableView Set<FinePosition>

    /**
     * Adds a position, configuring its display settings with [consumer].
     *
     * @param visualLocation The position to add.
     * @param consumer A lambda for configuring display settings using `BlockDisplaySettings`.
     * Defaults to an empty lambda.
     */
    fun addVisualLocation(
        visualLocation: FinePosition,
        consumer: BlockDisplaySettings.() -> Unit = {},
    ): Unit = addVisualLocation(visualLocation, BlockDisplaySettings.create(consumer))

    /**
     * Adds a position with the specified settings.
     *
     * @param visualLocation The position to add.
     * @param settings The display settings of the position; the visualizer keeps a copy.
     */
    fun addVisualLocation(visualLocation: FinePosition, settings: BlockDisplaySettings)

    /**
     * Adds several positions that share one set of settings.
     *
     * @param visualLocations The positions to add.
     * @param settings The display settings of every position; the visualizer keeps a copy.
     */
    fun addVisualLocations(
        visualLocations: Collection<FinePosition>,
        settings: BlockDisplaySettings,
    ) {
        addVisualLocations(visualLocations.map { it to settings })
    }

    /**
     * Adds several positions that share the settings that [consumer] configures.
     *
     * @param visualLocations The positions to add.
     * @param consumer A lambda for configuring display settings using `BlockDisplaySettings`.
     */
    fun addVisualLocations(
        visualLocations: Collection<FinePosition>,
        consumer: BlockDisplaySettings.() -> Unit = {},
    ) {
        addVisualLocations(visualLocations, BlockDisplaySettings.create(consumer))
    }

    /**
     * Adds several positions with their own settings.
     *
     * @param locations The positions with their display settings; the visualizer keeps copies.
     */
    fun addVisualLocations(locations: Collection<Pair<FinePosition, BlockDisplaySettings>>)

    /**
     * Removes a position.
     *
     * @param visualLocation The position to remove; a [org.bukkit.Location] matches the position
     * with the same coordinates.
     */
    fun removeVisualLocation(visualLocation: FinePosition)

    /**
     * Removes every position of the visualizer.
     */
    fun clearVisualLocations()
}
