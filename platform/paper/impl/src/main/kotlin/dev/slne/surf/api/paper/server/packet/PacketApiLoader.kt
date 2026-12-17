package dev.slne.surf.api.paper.server.packet

import com.github.retrooper.packetevents.PacketEvents
import dev.slne.surf.api.core.extensions.packetEvents
import dev.slne.surf.api.paper.nms.common.AbstractChannelInjector
import dev.slne.surf.api.paper.server.plugin
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder

object PacketApiLoader {

    fun onLoad() {
        setupPacketEvents()
    }

    fun onEnable() {
        packetEvents.init()
        AbstractChannelInjector.instance.register(plugin)
    }

    fun onDisable() {
        packetEvents.terminate()
        AbstractChannelInjector.instance.unregister()
    }

    private fun setupPacketEvents() {
        PacketEvents.setAPI(SpigotPacketEventsBuilder.build(plugin))
        packetEvents.load()
    }
}
