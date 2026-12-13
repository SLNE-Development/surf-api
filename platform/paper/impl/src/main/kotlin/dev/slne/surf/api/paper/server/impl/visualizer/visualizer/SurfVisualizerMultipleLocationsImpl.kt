@file:OptIn(NmsUseWithCaution::class, ExperimentalVisualizerApi::class)
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsCommonBridge
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.nms.bridges.packets.entity.SurfPaperNmsSpawnPackets
import dev.slne.surf.api.paper.region.TickThreadGuard
import dev.slne.surf.api.paper.server.impl.visualizer.SurfBukkitVisualizerApiImpl
import dev.slne.surf.api.paper.util.isChunkVisible
import dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerMultipleLocations
import dev.slne.surf.api.paper.visualizer.visualizer.UpdateStrategy
import io.papermc.paper.math.FinePosition
import it.unimi.dsi.fastutil.ints.Int2ObjectMap
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap
import it.unimi.dsi.fastutil.ints.IntOpenHashSet
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.lang.ref.WeakReference
import java.util.*
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * A visualizer of several positions of one world.
 *
 * It copies every position and every settings object it receives, so no caller holds a reference
 * to the state it displays.
 */
class SurfVisualizerMultipleLocationsImpl(
    plugin: Plugin,
    world: World,
) : AbstractSurfVisualizerImpl(plugin), SurfVisualizerMultipleLocations {
    private val worldReference = WeakReference(world)
    val world: World
        get() = worldReference.get() ?: error("World reference is no longer valid")

    fun getWorldIfPresent(): World? = worldReference.get()

    private val id2point = Int2ObjectOpenHashMap<VisualPoint>()
    private val point2Id = Object2IntOpenHashMap<VisualPoint>().apply {
        defaultReturnValue(NO_ID)
    }

    /**
     * The point ids per chunk key, kept in step with [id2point] under [lock], so a chunk the
     * player receives looks up its own points instead of scanning every point.
     */
    private val idsByChunk = Long2ObjectOpenHashMap<IntOpenHashSet>()

    private val sentToPlayers = HashMap<UUID, IntOpenHashSet>()

    private val lock = ReentrantReadWriteLock()

    override val visualLocations: Set<FinePosition>
        get() = readLocked { id2point.values.mapTo(HashSet()) { it.location } }

    private inline fun <R> readLocked(block: () -> R): R = lock.read(block)
    private inline fun <R> writeLocked(block: () -> R): R = lock.write(block)

    init {
        cleaner.register(
            this,
            MultiLocationCleanupState(uid, id2point, internalViewerUuids, sentToPlayers, lock),
        )
    }

    private class MultiLocationCleanupState(
        private val visualizerUuid: UUID,
        private val id2point: Int2ObjectMap<VisualPoint>,
        private val viewerUuids: MutableSet<UUID>,
        private val sentToPlayers: MutableMap<UUID, IntOpenHashSet>,
        private val lock: ReentrantReadWriteLock,
    ) : CleanupState() {
        override fun cleanup() {
            if (id2point.isEmpty()) return

            val allIds = lock.read { id2point.keys.toIntArray() }
            val despawn = SurfPaperNmsSpawnPackets.instance.despawn(*allIds)

            for (uuid in viewerUuids) {
                SurfBukkitVisualizerApiImpl.instance.onViewerRemoved(visualizerUuid, uuid)
                val player = Bukkit.getPlayer(uuid) ?: continue

                despawn.execute(player)
            }

            lock.write {
                id2point.clear()
                viewerUuids.clear()
                sentToPlayers.clear()
            }
        }
    }

    override fun onClose() {
        writeLocked {
            id2point.clear()
            point2Id.clear()
            idsByChunk.clear()
            sentToPlayers.clear()
        }
    }

    override fun startVisualizingInternal() {
        update(UpdateStrategy.ALL)
    }

    override fun stopVisualizingInternal() {
        val sentByViewer = writeLocked {
            viewerUuids.associateWith { viewerUuid -> sentToPlayers.remove(viewerUuid) }
        }

        for ((viewerUuid, ids) in sentByViewer) {
            if (ids.isNullOrEmpty()) continue

            val player = Bukkit.getPlayer(viewerUuid) ?: continue

            player.enterContextIfNeeded {
                despawnPacket(ids).execute(player)
            }
        }
    }

    override fun update(strategy: UpdateStrategy) {
        ensureNotClosed()
        if (!visualizing.get()) return
        if (!checkNotNullWorld()) return

        when (strategy) {
            UpdateStrategy.ALL -> {
                val pointsSnapshot = snapshotPoints()

                val version = currentStateVersion()

                for (viewer in viewerUuids) {
                    val player = Bukkit.getPlayer(viewer)

                    if (player == null) {
                        clearStaleData(viewer)
                        continue
                    }

                    player.enterContextIfNeeded {
                        if (!isActiveVersion(version)) return@enterContextIfNeeded

                        val previouslySent = drainSentToPlayer(viewer)

                        if (!previouslySent.isNullOrEmpty()) {
                            despawnPacket(previouslySent).execute(player)
                        }

                        if (!visualizing.get()) return@enterContextIfNeeded

                        val idsToMarkSent = IntOpenHashSet()
                        val spawn = PacketOperation.start()

                        for (entry in Int2ObjectMaps.fastIterable(pointsSnapshot)) {
                            val id = entry.intKey
                            val point = entry.value

                            if (player.isChunkVisible(
                                    world,
                                    point.chunkX,
                                    point.chunkZ,
                                ) && idsToMarkSent.add(id)
                            ) {
                                spawn += spawnPacket(id, point)
                            }
                        }

                        writeLocked {
                            if (!visualizing.get()) return@enterContextIfNeeded

                            getOrCreateSentToPlayer(viewer).addAll(idsToMarkSent)
                        }

                        spawn.execute(player)
                    }
                }
            }

            UpdateStrategy.POSITION -> {
                val version = currentStateVersion()

                for (viewer in viewerUuids) {
                    val player = Bukkit.getPlayer(viewer)

                    if (player == null) {
                        clearStaleData(viewer)
                        continue
                    }

                    player.enterContextIfNeeded {
                        if (!isActiveVersion(version)) return@enterContextIfNeeded
                        if (!visualizing.get()) return@enterContextIfNeeded

                        val sentIds = copySentIds(viewer)
                        val pointsSnapshot = snapshotPoints()

                        val operation = PacketOperation.start()
                        val idsToRemove = IntOpenHashSet()

                        for (id in sentIds) {
                            val point = pointsSnapshot.get(id)

                            if (point == null) {
                                idsToRemove.add(id)
                                continue
                            }

                            if (player.isChunkVisible(world, point.chunkX, point.chunkZ)) {
                                if (!visualizing.get()) continue

                                operation += updatePositionPacket(id, point)
                            } else {
                                idsToRemove.add(id)
                            }
                        }

                        if (idsToRemove.isNotEmpty()) {
                            writeLocked {
                                getSentToPlayer(viewer)?.removeAll(idsToRemove)
                            }
                            despawnPacket(idsToRemove).execute(player)
                        }

                        operation.execute(player)
                    }
                }
            }
        }
    }

    override fun addVisualLocation(visualLocation: FinePosition, settings: BlockDisplaySettings) {
        addPoint(VisualPoint(visualLocation.toImmutablePosition(), settings.clone()))
    }

    private fun addPoint(point: VisualPoint) {
        ensureNotClosed()
        val id = SurfPaperNmsCommonBridge.instance.nextEntityId()
        put(id, point)

        if (!visualizing.get()) return
        if (!checkNotNullWorld()) return

        for (viewer in viewerUuids) {
            val player = Bukkit.getPlayer(viewer)

            if (player == null) {
                clearStaleData(viewer)
                continue
            }

            spawn(player, id, point)
        }
    }

    override fun addVisualLocations(
        locations: Collection<Pair<FinePosition, BlockDisplaySettings>>,
    ) {
        ensureNotClosed()
        if (locations.isEmpty()) return

        val points = copiedPoints(locations)

        if (points.size == 1) {
            addPoint(points.single())

            return
        }

        if (!visualizing.get()) {
            for (point in points) {
                addPoint(point)
            }

            return
        }

        val toSpawn = Int2ObjectOpenHashMap<VisualPoint>()

        for (point in points) {
            val id = SurfPaperNmsCommonBridge.instance.nextEntityId()
            put(id, point)
            toSpawn.put(id, point)
        }

        val version = currentStateVersion()

        for (viewer in viewerUuids) {
            val player = Bukkit.getPlayer(viewer)

            if (player == null) {
                clearStaleData(viewer)
                continue
            }

            player.enterContextIfNeeded {
                if (!isActiveVersion(version)) return@enterContextIfNeeded
                if (!visualizing.get()) return@enterContextIfNeeded

                val idsToAdd = IntOpenHashSet()
                val spawnOperation = PacketOperation.start()

                for (entry in Int2ObjectMaps.fastIterable(toSpawn)) {
                    val id = entry.intKey
                    val point = entry.value

                    if (player.isChunkVisible(world, point.chunkX, point.chunkZ)) {
                        idsToAdd.add(id)
                        spawnOperation += spawnPacket(id, point)
                    }
                }

                writeLocked {
                    if (!visualizing.get()) return@enterContextIfNeeded

                    getOrCreateSentToPlayer(viewer).addAll(idsToAdd)
                }

                spawnOperation.execute(player)
            }
        }
    }

    /**
     * Copies the positions and the settings of [locations]. A settings object that several entries
     * share is copied once.
     */
    private fun copiedPoints(
        locations: Collection<Pair<FinePosition, BlockDisplaySettings>>,
    ): List<VisualPoint> {
        val copies = IdentityHashMap<BlockDisplaySettings, BlockDisplaySettings>()

        return locations.map { (location, settings) ->
            VisualPoint(
                location.toImmutablePosition(),
                copies.getOrPut(settings) { settings.clone() },
            )
        }
    }

    override fun removeVisualLocation(visualLocation: FinePosition) {
        ensureNotClosed()
        val result = remove(visualLocation.toImmutablePosition()) ?: return

        val (id, point) = result

        if (!visualizing.get()) return
        if (!checkNotNullWorld()) return

        for (viewer in viewerUuids) {
            val player = Bukkit.getPlayer(viewer)

            if (player == null) {
                clearStaleData(viewer)
                continue
            }

            despawn(player, id, point, true)
        }
    }

    override fun clearVisualLocations() {
        ensureNotClosed()
        val idsToRemove = readLocked {
            id2point.keys.toIntArray()
        }

        val version = currentStateVersion()

        if (checkNotNullWorld() && idsToRemove.isNotEmpty()) {
            for (viewer in viewerUuids) {
                val player = Bukkit.getPlayer(viewer)

                if (player == null) {
                    clearStaleData(viewer)
                    continue
                }

                player.enterContextIfNeeded {
                    if (!isActiveVersion(version)) return@enterContextIfNeeded

                    SurfPaperNmsSpawnPackets.instance.despawn(*idsToRemove).execute(player)
                }
            }
        }

        clear()
    }

    private fun put(id: Int, point: VisualPoint) {
        writeLocked {
            val previous = id2point.put(id, point)

            if (previous != null) {
                unindex(id, previous)
            }

            point2Id.put(point, id)
            idsByChunk.computeIfAbsent(point.chunkKey) { IntOpenHashSet() }.add(id)
        }
    }

    private fun remove(location: FinePosition): Pair<Int, VisualPoint>? {
        writeLocked {
            val point = point2Id.keys.find { it.location == location } ?: return null
            val id = point2Id.removeInt(point)
            if (id == NO_ID) return null

            id2point.remove(id)
            unindex(id, point)

            return id to point
        }
    }

    private fun unindex(id: Int, point: VisualPoint) {
        val chunkKey = point.chunkKey
        val ids = idsByChunk.get(chunkKey) ?: return

        ids.remove(id)

        if (ids.isEmpty()) {
            idsByChunk.remove(chunkKey)
        }
    }

    private fun clear() {
        writeLocked {
            id2point.clear()
            point2Id.clear()
            idsByChunk.clear()
            sentToPlayers.clear()
        }
    }

    private fun snapshotPoints(): Int2ObjectOpenHashMap<VisualPoint> {
        return readLocked {
            Int2ObjectOpenHashMap(id2point)
        }
    }

    private fun getSentToPlayer(uuid: UUID): IntOpenHashSet? {
        return readLocked {
            sentToPlayers[uuid]
        }
    }

    private fun getOrCreateSentToPlayer(uuid: UUID): IntOpenHashSet {
        return writeLocked {
            sentToPlayers.computeIfAbsent(uuid) { IntOpenHashSet() }
        }
    }

    private fun copySentIds(uuid: UUID): IntArray {
        return readLocked {
            sentToPlayers[uuid]?.toIntArray() ?: IntArray(0)
        }
    }

    private fun drainSentToPlayer(uuid: UUID): IntOpenHashSet? {
        return writeLocked {
            sentToPlayers.remove(uuid)
        }
    }

    private fun spawn(player: Player, id: Int, point: VisualPoint) {
        val version = currentStateVersion()
        player.enterContextIfNeeded {
            if (!isActiveVersion(version)) return@enterContextIfNeeded

            if (visualizing.get() && player.isChunkVisible(world, point.chunkX, point.chunkZ)) {
                writeLocked {
                    getOrCreateSentToPlayer(player.uniqueId).add(id)
                }
                spawnPacket(id, point).execute(player)
            }
        }
    }

    private fun despawn(player: Player, id: Int, point: VisualPoint, force: Boolean = false) {
        val version = currentStateVersion()
        player.enterContextIfNeeded {
            if (!isActiveVersion(version)) return@enterContextIfNeeded

            if (force || !player.isChunkVisible(world, point.chunkX, point.chunkZ)) {
                writeLocked {
                    getOrCreateSentToPlayer(player.uniqueId).remove(id)
                }
                SurfPaperNmsSpawnPackets.instance.despawn(id).execute(player)
            }
        }
    }

    private fun despawnPacket(ids: IntOpenHashSet): PacketOperation {
        return SurfPaperNmsSpawnPackets.instance.despawn(*ids.toIntArray())
    }

    private fun spawnPacket(id: Int, point: VisualPoint): PacketOperation {
        return SurfPaperNmsSpawnPackets.instance.spawnBlockDisplay(
            id,
            point.location,
            point.settings,
        )
    }

    private fun updatePositionPacket(id: Int, point: VisualPoint): PacketOperation {
        return SurfPaperNmsSpawnPackets.instance.teleport(id, point.location)
    }

    override fun onPlayerReceiveChunk(player: Player, chunk: Chunk) {
        ensureNotClosed()
        if (!visualizing.get()) return

        TickThreadGuard.instance.ensureTickThread(
            player,
            "Cannot receive async chunk load for visualizer",
        )

        if (chunk.world != getWorldIfPresent()) return

        val unsent = unsentPointsInChunk(player.uniqueId, Chunk.getChunkKey(chunk.x, chunk.z))
        if (unsent.isEmpty()) return

        val spawnOperation = PacketOperation.start()

        for (entry in Int2ObjectMaps.fastIterable(unsent)) {
            spawnOperation += spawnPacket(entry.intKey, entry.value)
        }

        writeLocked {
            getOrCreateSentToPlayer(player.uniqueId).addAll(unsent.keys)
        }

        spawnOperation.execute(player)
    }

    /**
     * The points in the chunk with [chunkKey] that were not sent to the player with [uuid] yet.
     */
    private fun unsentPointsInChunk(
        uuid: UUID,
        chunkKey: Long,
    ): Int2ObjectMap<VisualPoint> {
        return readLocked {
            val ids = idsByChunk.get(chunkKey) ?: return@readLocked Int2ObjectMaps.emptyMap()
            val unsent = Int2ObjectOpenHashMap<VisualPoint>()
            val sent = sentToPlayers[uuid]
            val iterator = ids.iterator()

            while (iterator.hasNext()) {
                val id = iterator.nextInt()
                if (sent != null && sent.contains(id)) continue

                val point = id2point.get(id) ?: continue
                unsent.put(id, point)
            }

            unsent
        }
    }

    override fun onPlayerUnloadChunk(player: Player, chunk: Chunk) {
        ensureNotClosed()
        if (!visualizing.get()) return

        TickThreadGuard.instance.ensureTickThread(
            player,
            "Cannot receive async chunk unload for visualizer",
        )

        val despawn = sentPointsToDespawn(player.uniqueId, chunk)
        if (despawn.isEmpty()) return

        writeLocked {
            getSentToPlayer(player.uniqueId)?.removeAll(despawn)
        }

        despawnPacket(despawn).execute(player)
    }

    /**
     * The ids sent to the player with [uuid] whose point lies in [chunk] or no longer exists.
     */
    private fun sentPointsToDespawn(uuid: UUID, chunk: Chunk): IntOpenHashSet {
        return readLocked {
            val despawn = IntOpenHashSet()
            val sent = sentToPlayers[uuid] ?: return@readLocked despawn
            val isOwnWorld = chunk.world == getWorldIfPresent()
            val iterator = sent.iterator()

            while (iterator.hasNext()) {
                val id = iterator.nextInt()
                val point = id2point.get(id)
                val isInChunk = isOwnWorld && point != null &&
                    point.chunkX == chunk.x && point.chunkZ == chunk.z

                if (point == null || isInChunk) {
                    despawn.add(id)
                }
            }

            despawn
        }
    }

    override fun onViewerRemoved(player: Player) {
        ensureNotClosed()

        val sent = drainSentToPlayer(player.uniqueId) ?: return
        if (sent.isEmpty()) return

        player.enterContextIfNeeded {
            despawnPacket(sent).execute(player)
        }
    }

    override fun clearStaleData(uuid: UUID) {
        drainSentToPlayer(uuid)
    }

    fun checkNotNullWorld(): Boolean {
        if (worldReference.get() == null) {
            visualizing.set(false)
            writeLocked {
                sentToPlayers.clear()
            }
            log.atWarning()
                .log("World reference is no longer valid, stopping visualizer")

            return false
        }

        return true
    }

    override fun toString(): String {
        return "SurfVisualizerMultipleLocationsImpl(id2point=$id2point, sentToPlayers=$sentToPlayers)"
    }

    private companion object {
        const val NO_ID = -1
    }
}
