package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.pdc.block.pdc
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.Server
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.persistence.PersistentDataType
import java.lang.ref.WeakReference

private val HELD_KEY = NamespacedKey("surfscenarioprobe", "held_marker")
private val FIRST_KEY = NamespacedKey("surfscenarioprobe", "first_marker")
private val SECOND_KEY = NamespacedKey("surfscenarioprobe", "second_marker")
private val BYTES_KEY = NamespacedKey("surfscenarioprobe", "bytes_marker")
private val COPIED_KEY = NamespacedKey("surfscenarioprobe", "copied_marker")
private val KEPT_KEY = NamespacedKey("surfscenarioprobe", "kept_marker")

/**
 * Runs [action] on the thread that owns the block at the position that [arguments] start with,
 * `<world> <x> <y> <z>`, after loading its chunk.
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
 * `fr0054-held-container <world> <x> <y> <z>`: takes the block's PDC container, waits until a
 * garbage collection cleared a weak canary, and then writes a value through the held container.
 *
 * Replies `stored` when the write reached the block, `threw <message>` when it failed, and
 * `canary-never-cleared` when no collection cleared the canary, which proves nothing.
 */
@SpringComponent
class HeldBlockContainerProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "fr0054-held-container"

    override suspend fun run(arguments: List<String>): String {
        return dispatchers.onBlock(server, arguments) { block ->
            val held = block.pdc()
            val canary = createCanary()

            if (!collectGarbageUntilCleared(canary)) return@onBlock "canary-never-cleared"

            try {
                held.set(HELD_KEY, PersistentDataType.STRING, "held")

                val stored = block.pdc().get(HELD_KEY, PersistentDataType.STRING)

                if (stored == "held") "stored" else "lost stored=$stored"
            } catch (failure: IllegalStateException) {
                "threw ${failure.message}"
            }
        }
    }

    private fun createCanary(): WeakReference<Any> = WeakReference(Any())

    private fun collectGarbageUntilCleared(canary: WeakReference<Any>): Boolean {
        repeat(MAX_COLLECTIONS) {
            System.gc()

            if (canary.get() == null) return true

            Thread.sleep(COLLECTION_PAUSE_MILLIS)
        }

        return false
    }

    private companion object {
        const val MAX_COLLECTIONS = 20
        const val COLLECTION_PAUSE_MILLIS = 20L
    }
}

/**
 * `fr0054-two-containers <world> <x> <y> <z>`: takes two PDC containers of one block, writes one
 * key through each, and replies which of the two keys the block holds afterwards, as
 * `first=<boolean> second=<boolean>`.
 */
@SpringComponent
class TwoBlockContainersProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "fr0054-two-containers"

    override suspend fun run(arguments: List<String>): String {
        return dispatchers.onBlock(server, arguments) { block ->
            val first = block.pdc()
            val second = block.pdc()

            first.set(FIRST_KEY, PersistentDataType.STRING, "1")
            second.set(SECOND_KEY, PersistentDataType.STRING, "2")

            val fresh = block.pdc()

            "first=${fresh.has(FIRST_KEY)} second=${fresh.has(SECOND_KEY)}"
        }
    }
}

/**
 * `fr0054-read-from-bytes <world> <x> <y> <z>`: reads serialized data that holds one key into the
 * block's PDC container through `readFromBytes`, and replies the key's value as a fresh container
 * of the block reads it, or `none`.
 */
@SpringComponent
class ReadFromBytesProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "fr0054-read-from-bytes"

    override suspend fun run(arguments: List<String>): String {
        return dispatchers.onBlock(server, arguments) { block ->
            val container = block.pdc()
            val serialized = container.adapterContext.newPersistentDataContainer()

            serialized.set(BYTES_KEY, PersistentDataType.STRING, "from-bytes")
            container.readFromBytes(serialized.serializeToBytes(), false)

            block.pdc().get(BYTES_KEY, PersistentDataType.STRING) ?: "none"
        }
    }
}

/**
 * `fr0054-copy-between-containers <world> <x> <y> <z>`: copies the block's PDC container into the
 * container of the block south of it, which holds a key of its own, and replies what the southern
 * block holds afterwards, as `copied=<value> kept=<value>`, or `threw <exception>` when the copy
 * failed.
 */
@SpringComponent
class CopyBetweenContainersProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "fr0054-copy-between-containers"

    override suspend fun run(arguments: List<String>): String {
        return dispatchers.onBlock(server, arguments) { block ->
            val targetBlock = block.getRelative(BlockFace.SOUTH)
            val source = block.pdc()

            source.set(COPIED_KEY, PersistentDataType.STRING, "copied")
            targetBlock.pdc().set(KEPT_KEY, PersistentDataType.STRING, "kept")

            try {
                source.copyTo(targetBlock.pdc(), true)
            } catch (failure: ClassCastException) {
                return@onBlock "threw ${failure.javaClass.simpleName}"
            }

            val target = targetBlock.pdc()
            val copied = target.get(COPIED_KEY, PersistentDataType.STRING)
            val kept = target.get(KEPT_KEY, PersistentDataType.STRING)

            "copied=$copied kept=$kept"
        }
    }
}

/**
 * `fr0054-sticky-piston <world> <x> <y> <z>`: places an unpowered sticky piston that faces east at
 * the position.
 */
@SpringComponent
class StickyPistonProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "fr0054-sticky-piston"

    override suspend fun run(arguments: List<String>): String {
        dispatchers.onBlock(server, arguments) { block ->
            block.blockData = Bukkit.createBlockData("minecraft:sticky_piston[facing=east]")
        }

        return "ok"
    }
}
