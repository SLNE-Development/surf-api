@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import io.papermc.paper.math.FinePosition
import org.bukkit.Chunk
import org.bukkit.util.NumberConversions

/**
 * A point of a visualizer. [location] and [settings] belong to the point: nothing outside holds a
 * reference to them.
 */
data class VisualPoint(
    val location: FinePosition,
    val settings: BlockDisplaySettings,
) {
    val chunkX get() = NumberConversions.floor(location.x()) shr 4
    val chunkZ get() = NumberConversions.floor(location.z()) shr 4
    val chunkKey get() = Chunk.getChunkKey(chunkX, chunkZ)
}
