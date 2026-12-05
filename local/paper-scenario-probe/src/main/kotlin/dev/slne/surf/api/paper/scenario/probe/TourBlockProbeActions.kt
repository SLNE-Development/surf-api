package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.pdc.block.pdc
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.*
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataType
import org.springframework.stereotype.Component

private val TOUR_BLOCK_KEY = NamespacedKey("surfscenarioprobe", "block_marker")

/**
 * Runs [action] on the thread that owns the block at the position `<world> <x> <y> <z>` that
 * [arguments] start with, after loading its chunk.
 */
private suspend fun <T> PaperDispatchers.onBlock(
    server: Server,
    arguments: List<String>,
    action: (Block) -> T,
): T {
    val (worldName, x, y, z) = arguments
    val world = server.getWorld(worldName) ?: throw IllegalArgumentException("no world $worldName")
    val location = Location(world, x.toDouble(), y.toDouble(), z.toDouble())

    world.getChunkAtAsync(location).await()

    return withContext(region(location)) { action(location.block) }
}

/**
 * `block-type <world> <x> <y> <z>`: the material of the block at the position.
 */
@Component
class BlockTypeProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "block-type"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            dispatchers.onBlock(server, arguments) { block -> block.type.name }
        }
    }
}

/**
 * `piston-push <world> <x> <y> <z> <value>`: builds a piston at the position that faces east, a
 * stone block east of it that holds [value] in its block data, and then a redstone block south of
 * the piston that powers it, so the piston pushes the stone block one block east.
 *
 * All three blocks share a chunk as long as the position's x and z lie at least two blocks from the
 * chunk's east and south edges.
 */
@Component
class PistonPushProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "piston-push"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val value = arguments[VALUE_ARGUMENT]

            dispatchers.onBlock(server, arguments) { piston ->
                val stone = piston.getRelative(1, 0, 0)
                val power = piston.getRelative(0, 0, 1)

                stone.type = Material.STONE
                stone.pdc().set(TOUR_BLOCK_KEY, PersistentDataType.STRING, value)
                piston.blockData = Bukkit.createBlockData("minecraft:piston[facing=east]")
                power.type = Material.REDSTONE_BLOCK
            }

            "ok"
        }
    }

    private companion object {
        const val VALUE_ARGUMENT = 4
    }
}
