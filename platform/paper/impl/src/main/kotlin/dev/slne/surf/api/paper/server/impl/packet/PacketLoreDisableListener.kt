package dev.slne.surf.api.paper.server.impl.packet

import dev.slne.surf.api.paper.event.BukkitListener
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketLoreRegistry
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent

/**
 * Unregisters the packet lore handlers of a plugin in its [PluginDisableEvent].
 *
 * Paper also fires the event for a plugin whose enable failed, including one that does not run on
 * surf-api.
 */
@NmsUseWithCaution
@BukkitListener
internal class PacketLoreDisableListener(
    private val packetLoreRegistry: PacketLoreRegistry,
) : Listener {

    @EventHandler
    fun onPluginDisable(event: PluginDisableEvent) {
        packetLoreRegistry.unregister(event.plugin)
    }
}
