@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizer
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerArea
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerMultipleLocations
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerSingleLocation
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import io.papermc.paper.math.FinePosition
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.plugin.Plugin
import org.jetbrains.annotations.ApiStatus
import java.util.*
import kotlin.time.Duration

/**
 * Creates visualizers and looks them up by their unique identifier.
 *
 * Every visualizer belongs to the plugin that creates it. surf-api closes a plugin's visualizers
 * when the plugin is disabled, area visualizers included. A visualizer created for a plugin that is
 * already disabled is not closed automatically.
 *
 * The visualizers copy what the caller passes in: later changes to a passed [Location], position
 * or [BlockDisplaySettings] do not reach the visualizer.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperVisualizerApi {

    /**
     * Creates a visualizer for a single fixed location.
     *
     * @param plugin The plugin that owns the visualizer.
     * @param location The location at which the visualizer is anchored; the visualizer keeps a
     * copy.
     * @return A visualizer anchored to the specified location.
     */
    fun createSingleLocationVisualizer(
        plugin: Plugin,
        location: Location,
    ): SurfVisualizerSingleLocation

    /**
     * Creates a visualizer for several positions of one world.
     *
     * @param plugin The plugin that owns the visualizer.
     * @param world The world of every position of the visualizer, fixed at creation.
     * @return A visualizer without positions.
     */
    fun createMultiLocationVisualizer(plugin: Plugin, world: World): SurfVisualizerMultipleLocations

    /**
     * Creates a visualizer that outlines the convex hull of its corners, as seen from above.
     *
     * @param plugin The plugin that owns the visualizer.
     * @param world The world of the area, fixed at creation.
     * @param initialSettings The settings of the outline blocks, copied; `null` for the default.
     * @param initialCorners The corners to start with. A corner with a NaN or infinite coordinate
     * is rejected with an [IllegalArgumentException].
     * @param useHighestYBlock Whether the outline sits on the highest block of each column instead
     * of at the height of the corners.
     * @param placeDelay The delay between two placed outline blocks.
     * @return A visualizer of the area.
     */
    fun createAreaVisualizer(
        plugin: Plugin,
        world: World,
        initialSettings: BlockDisplaySettings? = null,
        initialCorners: Collection<FinePosition> = emptyList(),
        useHighestYBlock: Boolean = false,
        placeDelay: Duration = Duration.ZERO,
    ): SurfVisualizerArea

    /**
     * Retrieves a `SurfVisualizer` instance by its unique identifier.
     *
     * This function searches for and returns a `SurfVisualizer` object associated with the provided
     * UUID. If no visualizer is found with the given identifier, the function returns `null`.
     *
     * @param uid The unique identifier of the visualizer to be retrieved.
     * @return The `SurfVisualizer` instance associated with the provided UUID, or `null` if no
     * match is found.
     */
    fun getByUid(uid: UUID): SurfVisualizer?

    /**
     * Static access to the [SurfPaperVisualizerApi] bean for surf-api's own entry points.
     */
    companion object {
        /**
         * The [SurfPaperVisualizerApi] bean of surf-api's root Spring context, resolved on first
         * use.
         *
         * @throws org.springframework.beans.factory.NoSuchBeanDefinitionException if the root
         * context provides no such bean
         */
        @InternalSurfApi
        val instance by surfBean<SurfPaperVisualizerApi>()
    }
}

/**
 * Retrieves a `SurfVisualizer` instance of the specified type `T` corresponding to the given unique
 * identifier (UID). If the visualizer with the provided UID exists and is of type `T`, it will be
 * returned; otherwise, `null` will be returned.
 *
 * @param uid The unique identifier of the visualizer to retrieve.
 * @return The visualizer instance of type `T` matching the given UID, or `null` if no matching
 * instance is found.
 */
inline fun <reified T : SurfVisualizer> SurfPaperVisualizerApi.getByUid(uid: UUID): T? {
    return getByUid(uid) as? T
}
