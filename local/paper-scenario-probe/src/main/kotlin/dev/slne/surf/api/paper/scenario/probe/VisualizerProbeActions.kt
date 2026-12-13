@file:OptIn(ExperimentalVisualizerApi::class)
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.visualizer.SurfPaperVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerMultipleLocations
import dev.slne.surf.api.spring.SpringComponent
import io.papermc.paper.math.FinePosition
import io.papermc.paper.math.Position
import kotlinx.coroutines.withContext
import org.bukkit.Server
import org.bukkit.plugin.Plugin
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * The visualizers the probe created, by id.
 *
 * surf-api holds visualizers weakly and closes one that is no longer referenced, so the probe
 * keeps them for the rest of the server run.
 */
@SpringComponent
class ProbeVisualizers {

    private val visualizers = ConcurrentHashMap<UUID, SurfVisualizerMultipleLocations>()

    fun add(visualizer: SurfVisualizerMultipleLocations) {
        visualizers[visualizer.uid] = visualizer
    }

    operator fun get(id: String): SurfVisualizerMultipleLocations {
        return visualizers[UUID.fromString(id)]
            ?: throw IllegalArgumentException("no visualizer $id")
    }
}

/**
 * `visualize <player> <x> <y> <z> [<x> <y> <z> ...]`: shows the player a started multi-location
 * visualizer of the player's world with a point at each position, and replies with its id.
 *
 * The points are added before the player becomes a viewer, so the player is sent the points of
 * the chunks the player already received.
 */
@SpringComponent
class VisualizeProbe(
    private val plugin: Plugin,
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val visualizerApi: SurfPaperVisualizerApi,
    private val visualizers: ProbeVisualizers,
) : ProbeAction {

    override val name = "visualize"

    override suspend fun run(arguments: List<String>): String {
        val player = server.onlinePlayer(arguments.first())
        val points = arguments.drop(1)
            .chunked(COORDINATES)
            .map(::point)

        val visualizer = withContext(dispatchers.entity(player)) {
            val visualizer = visualizerApi.createMultiLocationVisualizer(plugin, player.world)
            visualizers.add(visualizer)

            visualizer.addVisualLocations(points)
            visualizer.startVisualizing()
            visualizer.addViewer(player)
            visualizer
        }

        return visualizer.uid.toString()
    }

    private companion object {
        const val COORDINATES = 3
    }
}

/**
 * `remove-visual-point <visualizer id> <x> <y> <z>`: removes the point at the position from a
 * visualizer that `visualize` created.
 */
@SpringComponent
class RemoveVisualPointProbe(private val visualizers: ProbeVisualizers) : ProbeAction {

    override val name = "remove-visual-point"

    override suspend fun run(arguments: List<String>): String {
        val visualizer = visualizers[arguments.first()]

        visualizer.removeVisualLocation(point(arguments.drop(1)))

        return "ok"
    }
}

private fun point(coordinates: List<String>): FinePosition {
    val (x, y, z) = coordinates.map(String::toDouble)

    return Position.fine(x, y, z)
}
