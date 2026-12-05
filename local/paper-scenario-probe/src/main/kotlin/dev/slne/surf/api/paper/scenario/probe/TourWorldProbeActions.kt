package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.SurfApiPaper
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.Location
import org.bukkit.Server

/**
 * `worlds`: the names of the server's worlds, sorted, as `name,...`.
 */
@SpringComponent
class WorldsProbe(private val server: Server) : ProbeAction {

    override val name = "worlds"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            server.worlds.map { world -> world.name }.sorted().joinToString(",")
        }
    }
}

/**
 * `teleport-world <player> <world> <x> <y> <z>`: teleports the player to the centre of the block at
 * the position in another world, and replies with the name of the world the player is in.
 */
@SpringComponent
class TeleportWorldProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "teleport-world"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (playerName, worldName, x, y, z) = arguments
            val player = server.onlinePlayer(playerName)
            val world = server.getWorld(worldName) ?: throw IllegalArgumentException(
                "no world $worldName",
            )
            val destination = Location(
                world,
                x.toInt() + BLOCK_CENTRE,
                y.toDouble(),
                z.toInt() + BLOCK_CENTRE,
            )

            val teleport = withContext(dispatchers.entity(player)) {
                player.teleportAsync(destination)
            }

            check(teleport.await()) { "The teleport of $playerName was cancelled." }

            withContext(dispatchers.entity(player)) { player.world.name }
        }
    }

    private companion object {
        const val BLOCK_CENTRE = 0.5
    }
}

/**
 * `skip-time <world> <ticks>`: skips [ticks] ticks of time in the world smoothly through
 * [SurfApiPaper.skipTimeSmoothly], and replies `result=<result> before=<full time>
 * after=<full time>`.
 */
@SpringComponent
class SkipTimeProbe(
    private val server: Server,
    private val api: SurfApiPaper,
) : ProbeAction {

    override val name = "skip-time"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (worldName, ticks) = arguments
            val world = server.getWorld(worldName) ?: throw IllegalArgumentException(
                "no world $worldName",
            )
            val before = world.fullTime
            val result = api.skipTimeSmoothly(world, ticks.toLong())

            "result=$result before=$before after=${world.fullTime}"
        }
    }
}
