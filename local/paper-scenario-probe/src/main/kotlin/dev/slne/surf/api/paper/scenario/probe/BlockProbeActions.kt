package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.pdc.block.pdc
import dev.slne.surf.api.paper.util.computeHighestYBlock
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.Server
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataType
import org.bukkit.plugin.Plugin
import org.spongepowered.math.vector.Vector3i
import org.springframework.stereotype.Component

/**
 * Runs [action] on the thread that owns the block at the position that [arguments] start with,
 * `<world> <x> <y> <z>`, after loading its chunk.
 */
private suspend fun <T> PaperDispatchers.withBlock(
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
 * `set-block <world> <x> <y> <z> <material>`: sets the block at the position.
 */
@Component
class SetBlockProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "set-block"

    override suspend fun run(arguments: List<String>): String {
        val type = material(arguments[MATERIAL_ARGUMENT])

        dispatchers.withBlock(server, arguments) { block -> block.type = type }

        return "ok"
    }

    private companion object {
        const val MATERIAL_ARGUMENT = 4
    }
}

/**
 * `highest-y <world> <x> <z> [<x> <z> ...]`: the highest block Y of each column, computed by
 * surf-api's `computeHighestYBlock` on an async thread.
 *
 * Replies with the Y values as `y,...`, in the order of the columns.
 */
@Component
class HighestYProbe(
    private val server: Server,
    private val plugin: Plugin,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "highest-y"

    override suspend fun run(arguments: List<String>): String {
        val world = server.getWorld(arguments.first())
            ?: throw IllegalArgumentException("no world ${arguments.first()}")
        val columns = arguments.drop(1)
            .map(String::toInt)
            .chunked(2) { (x, z) -> Vector3i(x, 0, z) }

        val result = withContext(dispatchers.async) {
            columns.computeHighestYBlock(plugin, world)
        }

        return result.joinToString(",") { point -> point.y().toString() }
    }
}

/**
 * The key under which the probe stores a value in a block's persistent data container.
 */
private val BLOCK_DATA_KEY = NamespacedKey("surfscenarioprobe", "block_marker")

/**
 * `store-block-data <world> <x> <y> <z> <value>`: stores the value in the block's persistent data
 * container through surf-api's block PDC.
 */
@Component
class StoreBlockDataProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "store-block-data"

    override suspend fun run(arguments: List<String>): String {
        val value = arguments[VALUE_ARGUMENT]

        dispatchers.withBlock(server, arguments) { block ->
            block.pdc().set(BLOCK_DATA_KEY, PersistentDataType.STRING, value)
        }

        return "ok"
    }

    private companion object {
        const val VALUE_ARGUMENT = 4
    }
}

/**
 * `block-data <world> <x> <y> <z>`: the value that `store-block-data` stored for the block, read
 * through surf-api's block PDC, or `none`.
 */
@Component
class BlockDataProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "block-data"

    override suspend fun run(arguments: List<String>): String {
        return dispatchers.withBlock(server, arguments) { block ->
            block.pdc().get(BLOCK_DATA_KEY, PersistentDataType.STRING) ?: "none"
        }
    }
}

/**
 * `chunk-data-keys <world> <x> <y> <z>`: the keys in the persistent data container of the chunk
 * that holds the block at the position, as `namespace:key,...`, sorted, or `none`.
 *
 * surf-api's block PDC stores each block's container in its chunk's container, so the keys show
 * where that data lives.
 */
@Component
class ChunkDataKeysProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "chunk-data-keys"

    override suspend fun run(arguments: List<String>): String {
        val keys = dispatchers.withBlock(server, arguments) { block ->
            block.chunk.persistentDataContainer.keys.map(NamespacedKey::asString)
        }

        return keys.sorted().ifEmpty { listOf("none") }.joinToString(",")
    }
}

/**
 * `explode <world> <x> <y> <z> <power>`: creates an explosion without a source entity at the
 * centre of the block, which breaks blocks but sets no fire.
 */
@Component
class ExplodeProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "explode"

    override suspend fun run(arguments: List<String>): String {
        val power = arguments[POWER_ARGUMENT].toFloat()

        val hasExploded = dispatchers.withBlock(server, arguments) { block ->
            block.world.createExplosion(
                block.location.toCenterLocation(),
                power,
                false,
                true,
            )
        }

        check(hasExploded) { "The explosion was cancelled." }

        return "ok"
    }

    private companion object {
        const val POWER_ARGUMENT = 4
    }
}
