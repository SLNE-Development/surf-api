package dev.slne.surf.api.paper.server.impl.visualizer.visualizer

import dev.slne.surf.api.paper.nms.bridges.packets.entity.BlockDisplaySettings
import dev.slne.surf.api.paper.visualizer.visualizer.SurfVisualizer

/**
 * The settings a visualizer starts with when its caller passes none.
 */
internal fun defaultVisualizerSettings(): BlockDisplaySettings {
    return BlockDisplaySettings.create {
        blockData = SurfVisualizer.DEFAULT_BLOCK_TYPE.createBlockData()
    }
}
