package dev.slne.surf.api.paper.visualizer.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import org.bukkit.Location

/**
 * A visualizer anchored to a single [location], which carries its world and rotation.
 *
 * The visualizer copies the location and the settings it receives and hands out copies, so a
 * change to such an object changes nothing until it is assigned again.
 *
 * Note: This interface is part of an experimental API and may be subject to changes.
 */
@ExperimentalVisualizerApi
interface SurfVisualizerSingleLocation : SurfVisualizer {
    /**
     * The location the visualizer is anchored to.
     *
     * The getter returns a copy and the setter stores one. Assigning moves the visualization.
     *
     * @throws IllegalStateException if the visualizer is closed when the setter runs
     */
    var location: Location

    /**
     * The settings of the displayed block.
     *
     * The getter returns a copy and the setter stores one. Use [settings] with a lambda to change
     * them in place.
     *
     * @throws IllegalStateException if the visualizer is closed when the setter runs
     */
    var settings: BlockDisplaySettings

    /**
     * Changes the settings of the displayed block in place.
     *
     * @param consumer The change to apply to the settings.
     * @throws IllegalStateException if the visualizer is closed
     */
    fun settings(consumer: BlockDisplaySettings.() -> Unit)
}
