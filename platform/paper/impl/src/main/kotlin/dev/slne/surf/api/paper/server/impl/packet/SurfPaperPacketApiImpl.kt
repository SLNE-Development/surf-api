package dev.slne.surf.api.paper.server.impl.packet

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketLoreRegistry
import dev.slne.surf.api.paper.packet.SurfPaperPacketApi
import dev.slne.surf.api.paper.packet.lore.SurfPaperPacketLoreHandler
import dev.slne.surf.api.paper.server.packet.lore.PacketLoreOwnership
import org.bukkit.NamespacedKey
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Service

@NmsUseWithCaution
@Service
internal class SurfPaperPacketApiImpl(
    private val packetLoreRegistry: PacketLoreRegistry,
    private val ownership: PacketLoreOwnership,
) : SurfPaperPacketApi {

    override fun registerPacketLoreListener(
        plugin: Plugin,
        identifier: NamespacedKey,
        listener: SurfPaperPacketLoreHandler,
        priority: Short,
    ) {
        ownership.register(plugin) { registry ->
            registry.register(plugin, identifier, listener, priority)
        }
    }

    override fun registerPacketLoreListenerGlobal(
        plugin: Plugin,
        listener: SurfPaperPacketLoreHandler,
        priority: Short,
    ) {
        ownership.register(plugin) { registry -> registry.register(plugin, listener, priority) }
    }

    override fun unregisterPacketLoreListener(plugin: Plugin) {
        packetLoreRegistry.unregister(plugin)
    }

    override fun unregisterPacketLoreListener(identifier: NamespacedKey) {
        packetLoreRegistry.unregister(identifier)
    }
}
