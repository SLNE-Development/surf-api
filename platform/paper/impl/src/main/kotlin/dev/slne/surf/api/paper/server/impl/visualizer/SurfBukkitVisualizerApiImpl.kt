@file:OptIn(ExperimentalVisualizerApi::class)
@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer

import com.github.benmanes.caffeine.cache.Caffeine
import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.server.impl.visualizer.visualizer.*
import dev.slne.surf.api.paper.visualizer.SurfPaperVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizer
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerArea
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerSingleLocation
import dev.slne.surf.api.spring.surfBean
import io.papermc.paper.math.FinePosition
import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Service
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration

@Service
class SurfBukkitVisualizerApiImpl : SurfPaperVisualizerApi {
    private val visualizers = Caffeine.newBuilder()
        .weakValues()
        .build<UUID, AbstractSurfVisualizerImpl>()
    private val areaVisualizers = Caffeine.newBuilder()
        .weakValues()
        .build<UUID, SurfVisualizerAreaImpl>()

    private val playerToVisualizers = ConcurrentHashMap<UUID, MutableSet<UUID>>()

    override fun createSingleLocationVisualizer(
        plugin: Plugin,
        location: Location,
    ): SurfVisualizerSingleLocation {
        return SurfVisualizerSingleLocationImpl(plugin, location, defaultVisualizerSettings())
            .also { visualizers.put(it.uid, it) }
    }

    override fun createMultiLocationVisualizer(
        plugin: Plugin,
        world: World,
    ): SurfVisualizerMultipleLocationsImpl {
        return SurfVisualizerMultipleLocationsImpl(plugin, world)
            .also { visualizers.put(it.uid, it) }
    }

    override fun createAreaVisualizer(
        plugin: Plugin,
        world: World,
        initialSettings: BlockDisplaySettings?,
        initialCorners: Collection<FinePosition>,
        useHighestYBlock: Boolean,
        placeDelay: Duration,
    ): SurfVisualizerArea {
        return SurfVisualizerAreaImpl(
            useHighestYBlock,
            initialSettings,
            initialCorners,
            placeDelay,
            createMultiLocationVisualizer(plugin, world),
        ).also { areaVisualizers.put(it.uid, it) }
    }

    override fun getByUid(uid: UUID): SurfVisualizer? {
        return areaVisualizers.getIfPresent(uid) ?: visualizers.getIfPresent(uid)
    }

    private fun getActiveVisualizers(player: Player): List<AbstractSurfVisualizerImpl> {
        val visualizerUuids = playerToVisualizers[player.uniqueId] ?: return emptyList()

        return visualizerUuids.mapNotNull { uid ->
            visualizers.getIfPresent(uid)?.takeIf { !it.isClosed() && it.isVisualizing() }
        }
    }

    private fun getActiveAreaVisualizers(player: Player): List<SurfVisualizerAreaImpl> {
        val visualizerUuids = playerToVisualizers[player.uniqueId] ?: return emptyList()

        return visualizerUuids.mapNotNull { uid ->
            areaVisualizers.getIfPresent(uid)?.takeIf { !it.isClosed() && it.isVisualizing() }
        }
    }

    fun onViewerAdded(visualizerUid: UUID, playerUid: UUID) {
        playerToVisualizers.computeIfAbsent(playerUid) { ConcurrentHashMap.newKeySet() }
            .add(visualizerUid)
    }

    fun onViewerRemoved(visualizerUid: UUID, playerUid: UUID) {
        playerToVisualizers[playerUid]?.remove(visualizerUid)
    }

    fun processChunkReceiveUpdateForPlayer(player: Player, chunk: Chunk) {
        val activeAreas = getActiveAreaVisualizers(player)

        for (activeArea in activeAreas) {
            activeArea.onChunkBecameVisible(player, chunk)
        }

        val active = getActiveVisualizers(player)
        for (visualizer in active) {
            visualizer.onPlayerReceiveChunk(player, chunk)
        }
    }

    fun processChunkUnloadForPlayer(player: Player, chunk: Chunk) {
        val active = getActiveVisualizers(player)
        for (visualizer in active) {
            visualizer.onPlayerUnloadChunk(player, chunk)
        }
    }

    fun processPlayerQuit(player: Player) {
        playerToVisualizers.remove(player.uniqueId)

        for (active in visualizers.asMap().values) {
            if (active.isClosed()) continue

            active.removeViewer(player)
        }
    }

    fun onVisualizerClose(visualizer: AbstractSurfVisualizerImpl) {
        visualizers.invalidate(visualizer.uid)
        areaVisualizers.invalidate(visualizer.uid)
    }

    /**
     * Closes the visualizers of [plugin], area visualizers included.
     *
     * An area visualizer closes before its multi-location delegate, so that it cancels its own
     * work. Owners are compared by identity, because `PluginBase` equality is by name.
     */
    fun closeVisualizersOf(plugin: Plugin) {
        val owned = ArrayList<AutoCloseable>()

        for (area in areaVisualizers.asMap().values) {
            if (area.plugin === plugin) {
                owned += area
            }
        }

        for (visualizer in visualizers.asMap().values) {
            if (visualizer.plugin === plugin) {
                owned += visualizer
            }
        }

        for (visualizer in owned) {
            visualizer.close()
        }
    }

    companion object {
        internal val instance by surfBean<SurfBukkitVisualizerApiImpl>()
    }
}