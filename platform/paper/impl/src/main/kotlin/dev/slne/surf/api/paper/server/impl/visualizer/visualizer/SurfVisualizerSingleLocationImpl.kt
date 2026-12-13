@file:OptIn(NmsUseWithCaution::class, ExperimentalVisualizerApi::class)

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsCommonBridge
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.nms.bridges.packets.entity.SurfPaperNmsSpawnPackets
import dev.slne.surf.api.paper.server.impl.visualizer.SurfBukkitVisualizerApiImpl
import dev.slne.surf.api.paper.util.chunkX
import dev.slne.surf.api.paper.util.chunkZ
import dev.slne.surf.api.paper.util.isChunkVisible
import dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizerSingleLocation
import dev.slne.surf.api.paper.visualizer.visualizer.UpdateStrategy
import org.bukkit.Bukkit
import org.bukkit.Chunk
import org.bukkit.Location
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.util.*

/**
 * A visualizer of one location.
 *
 * It keeps copies of the location and the settings it receives and hands out copies, so no caller
 * holds a reference to the state it displays.
 */
class SurfVisualizerSingleLocationImpl(
    plugin: Plugin,
    location: Location,
    settings: BlockDisplaySettings,
) : AbstractSurfVisualizerImpl(plugin), SurfVisualizerSingleLocation {
    private val entityId = SurfPaperNmsCommonBridge.instance.nextEntityId()

    @Volatile
    private var anchor: Location = location.clone()

    @Volatile
    private var currentSettings: BlockDisplaySettings = settings.clone()

    override var location: Location
        get() = anchor.clone()
        set(value) {
            ensureNotClosed()
            anchor = value.clone()
            update(UpdateStrategy.POSITION)
        }

    override var settings: BlockDisplaySettings
        get() = currentSettings.clone()
        set(value) {
            ensureNotClosed()
            currentSettings = value.clone()
            update(UpdateStrategy.ALL)
        }

    init {
        cleaner.register(this, SingleLocationCleanupState(uid, entityId, internalViewerUuids))
    }

    private class SingleLocationCleanupState(
        private val uid: UUID,
        private val entityId: Int,
        private val viewerUuids: MutableSet<UUID>,
    ) : CleanupState() {
        override fun cleanup() {
            val despawn = SurfPaperNmsSpawnPackets.instance.despawn(entityId)

            for (uuid in viewerUuids) {
                SurfBukkitVisualizerApiImpl.instance.onViewerRemoved(uid, uuid)
                val player = Bukkit.getPlayer(uuid) ?: continue

                despawn.execute(player)
            }

            viewerUuids.clear()
        }
    }

    override fun onClose() {
    }

    override fun startVisualizingInternal() {
        update()
    }

    override fun stopVisualizingInternal() {
        for (uuid in viewerUuids) {
            val player = Bukkit.getPlayer(uuid) ?: continue

            despawnPacket().execute(player)
        }
    }

    override fun onPlayerReceiveChunk(player: Player, chunk: Chunk) {
        ensureNotClosed()

        if (chunk.world == anchor.world &&
            anchor.chunkX == chunk.x &&
            anchor.chunkZ == chunk.z
        ) {
            spawnPacket().execute(player)
        }
    }

    override fun onPlayerUnloadChunk(player: Player, chunk: Chunk) {
        ensureNotClosed()

        if (chunk.world == anchor.world &&
            anchor.chunkX == chunk.x &&
            anchor.chunkZ == chunk.z
        ) {
            despawnPacket().execute(player)
        }
    }

    override fun onViewerRemoved(player: Player) {
        ensureNotClosed()
        despawnPacket().execute(player)
    }

    override fun clearStaleData(uuid: UUID) {
    }

    override fun update(strategy: UpdateStrategy) {
        ensureNotClosed()
        if (!visualizing.get()) return

        when (strategy) {
            UpdateStrategy.ALL -> {
                val despawn = despawnPacket()
                val spawn = spawnPacket()

                for (viewer in viewerUuids) {
                    val player = Bukkit.getPlayer(viewer) ?: continue

                    player.enterContextIfNeeded {
                        despawn.execute(player)
                        if (!visualizing.get()) return@enterContextIfNeeded

                        val seesLocation = player.isChunkVisible(anchor)

                        if (seesLocation) {
                            spawn.execute(player)
                        }
                    }
                }
            }

            UpdateStrategy.POSITION -> {
                val updatePosition = updatePositionPacket()

                for (viewer in viewerUuids) {
                    val player = Bukkit.getPlayer(viewer) ?: continue

                    player.enterContextIfNeeded {
                        if (player.isChunkVisible(anchor)) {
                            if (!visualizing.get()) return@enterContextIfNeeded

                            updatePosition.execute(player)
                        } else {
                            despawnPacket().execute(player)
                        }
                    }
                }
            }
        }
    }

    override fun settings(consumer: BlockDisplaySettings.() -> Unit) {
        ensureNotClosed()
        currentSettings.consumer()
        update(UpdateStrategy.ALL)
    }

    private fun spawnPacket(): PacketOperation {
        return SurfPaperNmsSpawnPackets.instance.spawnBlockDisplay(
            entityId,
            anchor,
            currentSettings,
        )
    }

    private fun despawnPacket() = SurfPaperNmsSpawnPackets.instance.despawn(entityId)
    private fun updatePositionPacket(): PacketOperation {
        return SurfPaperNmsSpawnPackets.instance.teleport(
            entityId,
            anchor,
            anchor.yaw,
            anchor.pitch,
        )
    }

    override fun toString(): String {
        return "SurfVisualizerSingleLocationImpl(entityId=$entityId, location=$anchor, " +
            "settings=$currentSettings)"
    }
}
