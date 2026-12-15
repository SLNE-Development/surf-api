@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.util.getHighestBlockYAtBlockCoordinates
import dev.slne.surf.api.paper.visualizer.SurfPaperVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerArea
import dev.slne.surf.api.spring.SpringComponent
import io.papermc.paper.math.Position
import kotlinx.coroutines.withContext
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.plugin.Plugin
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The area visualizers the probe created.
 *
 * surf-api holds visualizers weakly and closes one that is no longer referenced, so the probe
 * keeps them for the rest of the server run.
 */
@SpringComponent
class ProbeAreaVisualizers {

    val visualizers = CopyOnWriteArrayList<SurfVisualizerArea>()
}

/**
 * `area-visualize <world> <x1> <z1> <x2> <z2> <viewer> [<viewer> ...]`: creates a started area
 * visualizer of the world with two corners at the given columns, whose points take the world's
 * highest block as their height, and adds each named player as a viewer, in whatever world the
 * player is.
 */
@SpringComponent
class AreaVisualizeProbe(
    private val plugin: Plugin,
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val visualizerApi: SurfPaperVisualizerApi,
    private val visualizers: ProbeAreaVisualizers,
) : ProbeAction {

    override val name = "area-visualize"

    override suspend fun run(arguments: List<String>): String {
        val world = server.getWorld(arguments.first())
            ?: throw IllegalArgumentException("no world ${arguments.first()}")
        val (x1, z1, x2, z2) = arguments
            .drop(1)
            .take(COORDINATES)
            .map(String::toDouble)
        val viewers = arguments.drop(1 + COORDINATES).map(server::onlinePlayer)

        withContext(dispatchers.main) {
            val visualizer = visualizerApi.createAreaVisualizer(
                plugin,
                world,
                initialCorners = listOf(Position.fine(x1, 0.0, z1), Position.fine(x2, 0.0, z2)),
                useHighestYBlock = true,
            )

            visualizers.visualizers += visualizer

            for (viewer in viewers) {
                visualizer.addViewer(viewer)
            }

            visualizer.startVisualizing()
        }

        return "ok"
    }

    private companion object {
        const val COORDINATES = 4
    }
}

/**
 * `area-expected-y <world> <x> <z>`: the height an area visualizer of the world gives a point in
 * the column, which is the world's highest block there plus one, read the way the visualizer
 * reads it.
 */
@SpringComponent
class AreaExpectedYProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "area-expected-y"

    override suspend fun run(arguments: List<String>): String {
        val (worldName, x, z) = arguments
        val world = server.getWorld(worldName)
            ?: throw IllegalArgumentException("no world $worldName")
        val column = Location(world, x.toDouble(), 0.0, z.toDouble())

        return withContext(dispatchers.region(column)) {
            val snapshot = column.chunk.getChunkSnapshot(true, false, false, false)
            val highest = snapshot.getHighestBlockYAtBlockCoordinates(column.blockX, column.blockZ)

            "${highest + 1}"
        }
    }
}
