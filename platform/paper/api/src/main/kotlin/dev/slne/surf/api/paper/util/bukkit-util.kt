@file:JvmName("UtilBukkit")
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.util

import dev.slne.surf.api.common.util.getCallerClass
import dev.slne.surf.api.paper.SurfApiPaper
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.extensions.server
import dev.slne.surf.api.paper.plugin.SurfPaperPluginRuntime
import io.papermc.paper.math.BlockPosition
import io.papermc.paper.math.Position
import kotlinx.coroutines.*
import kotlinx.coroutines.future.await
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.bukkit.*
import org.bukkit.block.Block
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.java.JavaPlugin
import org.spongepowered.math.vector.Vector3d
import org.spongepowered.math.vector.Vector3i
import java.util.*
import java.util.function.Consumer

/**
 * Creates a [NamespacedKey] using the calling plugin and the given name.
 *
 * @param name The key name.
 * @return The created [NamespacedKey].
 * @throws IllegalStateException If the calling plugin cannot be determined.
 */
fun namespacedKey(name: String): NamespacedKey {
    return NamespacedKey(getCallingPlugin(), name)
}

/**
 * Retrieves the [JavaPlugin] that called this method.
 *
 * The caller is the first class that is not the `UtilBukkit` facade, so [namespacedKey] and the
 * default argument of [depth] do not resolve as the caller.
 *
 * @param depth The number of frames to skip, starting at the caller's first frame; `0` resolves the
 * caller.
 * @return The calling [JavaPlugin].
 * @throws IllegalStateException If the caller class cannot be determined.
 */
fun getCallingPlugin(depth: Int = 0): JavaPlugin {
    val caller = getCallerClass(depth) ?: error("Cannot determine caller class")

    return JavaPlugin.getProvidingPlugin(caller)
}

/**
 * Iterates over all online players and performs the given action.
 *
 * @param action The action to perform on each player.
 */
fun forEachPlayer(action: (player: Player) -> Unit) {
    Bukkit.getOnlinePlayers().forEach(action)
}

/**
 * Executes a suspendable action on each online player on the thread that owns the player,
 * optionally concurrently.
 *
 * A player that is removed before or while its turn is skipped; the remaining players are still
 * processed. Cancellation of the calling coroutine aborts the iteration.
 *
 * @param plugin The plugin whose dispatchers run the action.
 * @param concurrent If `true`, actions will run concurrently; otherwise, sequentially. Default is
 * `false`.
 * @param action The suspendable action to perform on each player.
 */
suspend fun forEachPlayerInRegion(
    plugin: Plugin,
    concurrent: Boolean = false,
    action: suspend (player: Player) -> Unit,
) {
    val dispatchers = SurfPaperPluginRuntime.get().dispatchers(plugin)

    if (concurrent) {
        coroutineScope {
            for (player in server.onlinePlayers) {
                launch {
                    runOnPlayerThread(dispatchers, player, action)
                }
            }
        }
    } else {
        for (player in server.onlinePlayers) {
            runOnPlayerThread(dispatchers, player, action)
        }
    }
}

/**
 * Runs [action] for [player] on its entity dispatcher and swallows the cancellation that the
 * dispatcher raises for a removed entity, but not the cancellation of the calling coroutine.
 */
private suspend fun runOnPlayerThread(
    dispatchers: PaperDispatchers,
    player: Player,
    action: suspend (player: Player) -> Unit,
) {
    try {
        withContext(dispatchers.entity(player)) {
            action(player)
        }
    } catch (_: CancellationException) {
        currentCoroutineContext().ensureActive()
    }
}

/**
 * Gets the chunk X coordinate of this location.
 */
val Location.chunkX get() = blockX shr 4

/**
 * Gets the chunk X coordinate of this position.
 */
val Position.chunkX get() = blockX() shr 4

/**
 * Gets the chunk Z coordinate of this position.
 */
val Position.chunkZ get() = blockZ() shr 4

/**
 * Gets the chunk Z coordinate of this location.
 */
val Location.chunkZ get() = blockZ shr 4

/**
 * Gets the chunk key of this location.
 */
val Location.chunkKey get() = Chunk.getChunkKey(this)

/**
 * Converts this [Location] to a Sponge [Vector3d].
 *
 * @receiver The source location.
 * @return A [Vector3d] with the same x, y, and z coordinates.
 */
fun Location.toVector3d(): Vector3d {
    return Vector3d(
        this.x,
        this.y,
        this.z,
    )
}

/**
 * Converts an iterable of UUIDs to a list of online [Player] instances.
 *
 * @receiver The collection of UUIDs.
 * @return A list of [Player] instances corresponding to the UUIDs, excluding offline players.
 */
fun Iterable<UUID>.toPlayers(): List<Player> = mapNotNull { Bukkit.getPlayer(it) }

/**
 * Converts an iterable of UUIDs to a list of [OfflinePlayer] instances.
 *
 * @receiver The collection of UUIDs.
 * @return A list of matching [OfflinePlayer] instances.
 */
fun Iterable<UUID>.toOfflinePlayers(): List<OfflinePlayer> {
    return mapNotNull { Bukkit.getOfflinePlayer(it) }
}

/**
 * Converts a sequence of UUIDs to a sequence of online [Player] instances.
 *
 * @receiver The sequence of UUIDs.
 * @return A list of [Player] instances corresponding to the UUIDs, excluding offline players.
 */
fun Sequence<UUID>.toPlayers(): Sequence<Player> = mapNotNull { Bukkit.getPlayer(it) }

/**
 * Converts a sequence of UUIDs to a sequence of [OfflinePlayer] instances.
 *
 * @receiver The sequence of UUIDs.
 * @return A sequence of matching [OfflinePlayer] instances.
 */
fun Sequence<UUID>.toOfflinePlayers(): Sequence<OfflinePlayer> {
    return mapNotNull { Bukkit.getOfflinePlayer(it) }
}

/**
 * Checks if the player can see the specified location.
 *
 * @receiver The player.
 * @param location The location to check.
 * @return `true` if the player can see the location, `false` otherwise.
 */
fun Player.isChunkVisible(location: Location): Boolean {
    return this.world == location.world && this.isChunkSent(Chunk.getChunkKey(location))
}

/**
 * Checks whether the player can currently see the specified chunk in a world.
 *
 * @receiver The player to check visibility for.
 * @param world The world the chunk belongs to.
 * @param chunkX The chunk x-coordinate.
 * @param chunkZ The chunk z-coordinate.
 * @return `true` if the chunk is sent to the player in the same world, otherwise `false`.
 */
fun Player.isChunkVisible(world: World, chunkX: Int, chunkZ: Int): Boolean {
    if (this.world != world) return false

    return this.isChunkSent(Chunk.getChunkKey(chunkX, chunkZ))
}

/**
 * Extracts the x-coordinate from a packed chunk key.
 *
 * @param key The packed chunk key from [Chunk.getChunkKey].
 * @return The unpacked chunk x-coordinate.
 */
fun getXFromChunkKey(key: Long): Int {
    return (key and 0xFFFF_FFFFL).toInt()
}

/**
 * Extracts the z-coordinate from a packed chunk key.
 *
 * @param key The packed chunk key from [Chunk.getChunkKey].
 * @return The unpacked chunk z-coordinate.
 */
fun getZFromChunkKey(key: Long): Int {
    return (key ushr 32).toInt()
}

/**
 * Resolves the highest block Y value for absolute block coordinates within this snapshot.
 *
 * @param blockX The absolute block x-coordinate.
 * @param blockZ The absolute block z-coordinate.
 * @return The highest Y value at the given block coordinates.
 */
fun ChunkSnapshot.getHighestBlockYAtBlockCoordinates(
    blockX: Int,
    blockZ: Int,
): Int {
    return getHighestBlockYAt(blockX and 15, blockZ and 15)
}

/**
 * Computes the highest solid block Y value for each input x/z point.
 *
 * Each chunk is loaded asynchronously, then its [HeightMap.MOTION_BLOCKING] heightmap is read
 * directly on the thread that owns the chunk. The caller may be on any thread.
 *
 * Region work that has to change threads runs on the dispatchers of [plugin], which reject it once
 * [plugin] is disabled; the call then fails with a [CancellationException]. A read that already
 * runs on the owning thread is not dispatched and is not rejected. Cancelling the calling
 * coroutine also stops the call.
 *
 * @receiver The collection of x/y/z vectors; only x and z are used as input coordinates.
 * @param plugin The plugin whose dispatchers run the region work.
 * @param world The world to query.
 * @return A list of vectors containing the original x/z and the computed highest y value, in the
 * order of the receiver.
 * @throws IllegalStateException If [plugin] does not run on surf-api or has not loaded.
 */
suspend fun Collection<Vector3i>.computeHighestYBlock(
    plugin: Plugin,
    world: World,
): List<Vector3i> {
    val dispatchers = SurfPaperPluginRuntime.get().dispatchers(plugin)
    val points = toList()
    val pointIndicesByChunk = points.indices.groupBy { index ->
        val point = points[index]

        Chunk.getChunkKey(point.x() shr 4, point.z() shr 4)
    }
    val heights = IntArray(points.size)
    val chunkLoads = Semaphore(MAX_CONCURRENT_CHUNK_LOADS)

    coroutineScope {
        val chunkReads = pointIndicesByChunk.map { (chunkKey, pointIndices) ->
            async {
                chunkLoads.withPermit {
                    val chunkX = getXFromChunkKey(chunkKey)
                    val chunkZ = getZFromChunkKey(chunkKey)

                    world.getChunkAtAsync(chunkX, chunkZ).await()

                    withContext(dispatchers.region(world, chunkX, chunkZ)) {
                        for (index in pointIndices) {
                            val point = points[index]

                            heights[index] = world.getHighestBlockYAt(
                                point.x(),
                                point.z(),
                                HeightMap.MOTION_BLOCKING,
                            )
                        }
                    }
                }
            }
        }

        chunkReads.awaitAll()
    }

    return points.mapIndexed { index, point -> Vector3i(point.x(), heights[index], point.z()) }
}

private const val MAX_CONCURRENT_CHUNK_LOADS = 16

/**
 * Asynchronously resolves a block at the given [BlockPosition], ensuring the target chunk is
 * loaded.
 *
 * @receiver The world to resolve the block in.
 * @param pos The absolute block position.
 * @return The resolved [Block] instance.
 */
suspend fun World.getBlockAtAsync(pos: BlockPosition): Block {
    val chunkX = pos.blockX() shr 4
    val chunkZ = pos.blockZ() shr 4
    val dispatchers = SurfPaperPluginRuntime.get()
        .dispatchers(JavaPlugin.getProvidingPlugin(SurfApiPaper::class.java))
    val chunk = getChunkAtAsync(chunkX, chunkZ).await()

    return withContext(dispatchers.region(this, chunkX, chunkZ)) {
        chunk.getBlock(
            pos.blockX() and 15,
            pos.blockY(),
            pos.blockZ() and 15,
        )
    }
}

/**
 * Runs an action once the chunk at the given [Location] is loaded asynchronously.
 * The [action] is executed on the owning tick thread of the target chunk.
 *
 * @receiver The world that owns the chunk.
 * @param location A location inside the target chunk.
 * @param action The action executed with the loaded [Chunk].
 * @return The result produced by [action].
 */
suspend fun <R> World.doInChunkAsync(
    location: Location,
    action: (Chunk) -> R,
): R = doInChunkAsync(location.chunkX, location.chunkZ, action)

/**
 * Runs an action once the chunk at the given chunk coordinates is loaded asynchronously.
 * The [action] is executed on the owning tick thread of the target chunk.
 *
 * @receiver The world that owns the chunk.
 * @param chunkX The chunk x-coordinate.
 * @param chunkZ The chunk z-coordinate.
 * @param action The action executed with the loaded [Chunk].
 * @return The result produced by [action].
 */
suspend fun <R> World.doInChunkAsync(
    chunkX: Int,
    chunkZ: Int,
    action: (Chunk) -> R,
): R {
    val deferred = CompletableDeferred<R>()
    getChunkAtAsync(
        chunkX, chunkZ,
        Consumer { chunk ->
            try {
                deferred.complete(action(chunk))
            } catch (e: Exception) {
                deferred.completeExceptionally(e)
            }
        },
    )

    return deferred.await()
}

typealias BukkitSound = Sound