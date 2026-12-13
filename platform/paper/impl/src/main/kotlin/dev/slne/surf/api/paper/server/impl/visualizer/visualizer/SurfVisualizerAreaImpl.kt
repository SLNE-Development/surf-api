@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import com.github.benmanes.caffeine.cache.Caffeine
import dev.slne.surf.api.common.algorithms.convexHull2D
import dev.slne.surf.api.common.math.VoxelLineTracer
import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.server.coroutine.surfDispatchers
import dev.slne.surf.api.paper.server.coroutine.surfScope
import dev.slne.surf.api.paper.util.getHighestBlockYAtBlockCoordinates
import dev.slne.surf.api.paper.util.getXFromChunkKey
import dev.slne.surf.api.paper.util.getZFromChunkKey
import dev.slne.surf.api.paper.util.isChunkVisible
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizer
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerArea
import io.papermc.paper.math.FinePosition
import io.papermc.paper.math.Position
import it.unimi.dsi.fastutil.longs.LongOpenHashSet
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.consumeEach
import kotlinx.coroutines.future.await
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.ChunkSnapshot
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.bukkit.util.NumberConversions
import org.spongepowered.math.vector.Vector3d
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

/**
 * A visualizer of an area, drawn through a multi-location [delegate].
 *
 * The outline is the convex hull of the corners. Corners and settings are copies, and every
 * mutator throws [IllegalStateException] once the visualizer is closed.
 */
class SurfVisualizerAreaImpl(
    private val useHighestYBlock: Boolean,
    initialSettings: BlockDisplaySettings?,
    initialCorners: Collection<FinePosition>,
    private val placeDelay: Duration,
    private val delegate: SurfVisualizerMultipleLocationsImpl,
) : SurfVisualizer by delegate, SurfVisualizerArea {

    val plugin: Plugin get() = delegate.plugin

    private val corners = ConcurrentHashMap.newKeySet<FinePosition>(initialCorners.size)
    override val cornerLocations: Set<FinePosition> get() = corners.toSet()
    private val computationChannel = Channel<Unit>(Channel.CONFLATED)

    private val scope = surfScope.let { root ->
        CoroutineScope(
            root.coroutineContext + SupervisorJob(
                root.coroutineContext[Job],
            ) + surfDispatchers.main,
        )
    }

    private var workerJob: Job? = null

    @Volatile
    private var currentSettings = initialSettings?.clone() ?: defaultVisualizerSettings()

    override var settings: BlockDisplaySettings
        get() = currentSettings.clone()
        set(value) {
            ensureNotClosed()
            currentSettings = value.clone()
            launchRecompute()
        }

    /**
     * Pending edge points grouped by chunk key, awaiting Y resolution.
     * These are the raw 2D points (y=0) from the hull computation.
     * Once a chunk becomes visible to any viewer, the points are resolved,
     * added to the delegate, and removed from this map.
     */
    private val pendingByChunk = ConcurrentHashMap<Long, MutableSet<Vector3d>>()

    /**
     * Cache of chunk snapshots for Y resolution. Avoids re-loading chunks
     * that were already resolved.
     */
    private val snapshotCache = Caffeine.newBuilder()
        .maximumSize(512)
        .build<Long, ChunkSnapshot>()

    /**
     * The settings snapshot captured at recompute time, used for lazily resolved points.
     */
    @Volatile
    private var pendingSettings: BlockDisplaySettings? = null

    init {
        initialCorners.requireFiniteCorners()
        corners.addAll(initialCorners.map { it.toImmutablePosition() })

        if (corners.isNotEmpty()) {
            launchRecompute()
        }
    }

    override fun settings(consumer: BlockDisplaySettings.() -> Unit) {
        ensureNotClosed()
        currentSettings.consumer()
        launchRecompute()
    }

    override fun addCornerLocation(location: FinePosition) {
        ensureNotClosed()
        location.requireFiniteCorner()

        if (corners.add(location.toImmutablePosition())) {
            launchRecompute()
        }
    }

    override fun removeCornerLocation(location: FinePosition) {
        ensureNotClosed()

        if (corners.remove(location.toImmutablePosition())) {
            launchRecompute()
        }
    }

    override fun clearCornerLocations() {
        ensureNotClosed()

        if (corners.isNotEmpty()) {
            corners.clear()
            launchRecompute()
        }
    }

    override fun setCornerLocations(locations: Collection<FinePosition>) {
        ensureNotClosed()
        locations.requireFiniteCorners()

        val newCorners = locations.mapTo(HashSet()) { it.toImmutablePosition() }

        if (corners != newCorners) {
            corners.clear()
            corners.addAll(newCorners)
            launchRecompute()
        }
    }

    private fun ensureNotClosed() {
        check(!delegate.isClosed()) { "Visualizer is already closed!" }
    }

    private fun launchRecompute() {
        computationChannel.trySend(Unit)
    }

    private fun startRecompute() {
        workerJob?.cancel("Visualizer recompute cancelled.")
        workerJob = scope.launch {
            computationChannel.consumeEach {
                recompute()
            }
        }
    }

    private suspend fun recompute() {
        if (delegate.isClosed()) return

        val cornersSnapshot = corners.mapTo(LinkedHashSet()) { it.toVector3d() }
        val settingsSnapshot = currentSettings.clone()

        delegate.clearVisualLocations()
        pendingByChunk.clear()
        snapshotCache.invalidateAll()
        pendingSettings = null

        if (cornersSnapshot.size < 2) return
        if (!delegate.checkNotNullWorld()) return

        currentCoroutineContext().ensureActive()

        val hull = cornersSnapshot.convexHull2D()
        val edgePoints = LinkedHashSet<Vector3d>()

        for (i in hull.indices) {
            edgePoints += VoxelLineTracer.trace(
                p0 = hull[i].floorToBlockColumn(),
                p1 = hull[(i + 1) % hull.size].floorToBlockColumn(),
            )
        }

        currentCoroutineContext().ensureActive()


        if (!useHighestYBlock) {
            // No height resolution needed — add all points directly
            if (placeDelay.isPositive()) {
                for ((i, point) in edgePoints.withIndex()) {
                    currentCoroutineContext().ensureActive()
                    delegate.addVisualLocation(point.toFinePosition(), settingsSnapshot)

                    if (i < edgePoints.size - 1) {
                        delay(placeDelay)
                    }
                }
            } else {
                delegate.addVisualLocations(
                    edgePoints.map { it.toFinePosition() },
                    settingsSnapshot,
                )
            }

            return
        }

        pendingSettings = settingsSnapshot

        for (point in edgePoints) {
            val chunkKey = Chunk.getChunkKey(
                NumberConversions.floor(point.x()) shr 4,
                NumberConversions.floor(point.z()) shr 4,
            )
            pendingByChunk.computeIfAbsent(chunkKey) {
                ConcurrentHashMap.newKeySet()
            }.add(point)
        }

        currentCoroutineContext().ensureActive()

        if (delegate.isVisualizing() && delegate.hasViewers()) {
            resolveVisibleChunks(settingsSnapshot)
        }
    }

    /**
     * Resolves pending chunks that are currently visible to at least one viewer.
     * Called after recompute and after startVisualizing.
     */
    private suspend fun resolveVisibleChunks(settingsSnapshot: BlockDisplaySettings) {
        val world = delegate.world

        val visibleKeys = LongOpenHashSet()

        for (viewerUuid in delegate.viewerUuids) {
            val player = Bukkit.getPlayer(viewerUuid) ?: continue

            for (chunkKey in pendingByChunk.keys) {
                val cx = getXFromChunkKey(chunkKey)
                val cz = getZFromChunkKey(chunkKey)

                if (player.isChunkVisible(world, cx, cz)) {
                    visibleKeys.add(chunkKey)
                }
            }
        }

        for (chunkKey in visibleKeys.toLongArray()) {
            currentCoroutineContext().ensureActive()
            resolveChunk(chunkKey, settingsSnapshot)
        }
    }

    private suspend fun resolveChunk(chunkKey: Long, settingsSnapshot: BlockDisplaySettings) {
        val points = pendingByChunk.remove(chunkKey) ?: return
        val world = delegate.getWorldIfPresent() ?: return

        val snapshot = getOrLoadSnapshot(chunkKey, world) ?: return

        val resolvedPoints = points.map { point ->
            val y = snapshot.getHighestBlockYAtBlockCoordinates(
                NumberConversions.floor(point.x()),
                NumberConversions.floor(point.z()),
            )
            Position.fine(point.x(), (y + 1).toDouble(), point.z()) to settingsSnapshot
        }

        if (placeDelay.isPositive()) {
            for ((i, pair) in resolvedPoints.withIndex()) {
                currentCoroutineContext().ensureActive()
                delegate.addVisualLocation(pair.first, pair.second)

                if (i < resolvedPoints.size - 1) {
                    delay(placeDelay)
                }
            }
        } else {
            delegate.addVisualLocations(resolvedPoints)
        }
    }

    private suspend fun getOrLoadSnapshot(chunkKey: Long, world: World): ChunkSnapshot? {
        val cached = snapshotCache.getIfPresent(chunkKey)
        if (cached != null) return cached

        val cx = getXFromChunkKey(chunkKey)
        val cz = getZFromChunkKey(chunkKey)

        return world.getChunkAtAsync(cx, cz).thenApply { chunk ->
            chunk.getChunkSnapshot(true, false, false, false).also {
                snapshotCache.put(chunkKey, it)
            }
        }.await()
    }

    fun onChunkBecameVisible(player: Player, chunk: Chunk) {
        if (!useHighestYBlock) return
        if (!delegate.isVisualizing()) return
        if (delegate.isClosed()) return

        val chunkKey = chunk.chunkKey
        val points = pendingByChunk.remove(chunkKey) ?: return

        // We're on the tick thread and the chunk is loaded — snapshot is cheap
        val snapshot = chunk.getChunkSnapshot(true, false, false, false)
        snapshotCache.put(chunkKey, snapshot)

        val settingsSnapshot = pendingSettings?.clone() ?: return

        val resolvedPoints = points.map { point ->
            val y = snapshot.getHighestBlockYAtBlockCoordinates(
                NumberConversions.floor(point.x()),
                NumberConversions.floor(point.z()),
            )
            Position.fine(point.x(), (y + 1).toDouble(), point.z()) to settingsSnapshot
        }

        // Add to delegate — this will also spawn for the player since
        // delegate.isVisualizing() is true and the player is a viewer
        delegate.addVisualLocations(resolvedPoints)
    }

    override fun startVisualizing(): Boolean {
        startRecompute()
        val result = delegate.startVisualizing()

        if (result && useHighestYBlock && pendingByChunk.isNotEmpty()) {
            val settingsSnapshot = pendingSettings ?: return true

            scope.launch {
                resolveVisibleChunks(settingsSnapshot)
            }
        }

        return result
    }

    override fun stopVisualizing(): Boolean {
        scope.coroutineContext[Job]?.cancelChildren()

        return delegate.stopVisualizing()
    }

    override fun close() {
        scope.cancel("Visualizer closed.")
        computationChannel.close()
        pendingByChunk.clear()
        snapshotCache.invalidateAll()
        pendingSettings = null
        delegate.close()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SurfVisualizerAreaImpl) return false

        if (delegate != other.delegate) return false

        return true
    }

    override fun hashCode(): Int {
        return delegate.hashCode()
    }

    override fun toString(): String {
        return "SurfVisualizerAreaImpl(useHighestYBlock=$useHighestYBlock, corners=$corners, " +
            "settings=$currentSettings)"
    }
}