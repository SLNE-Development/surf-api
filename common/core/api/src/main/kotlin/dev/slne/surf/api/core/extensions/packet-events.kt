package dev.slne.surf.api.core.extensions

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.wrapper.PacketWrapper
import dev.slne.surf.api.core.SurfApiCore
import java.util.*

val packetEvents get() = PacketEvents.getAPI() ?: error("PacketEvents API is not yet initialized")

/**
 * Sends the current packet to the online player with the provided UUID.
 *
 * Does nothing when no such player is online, on every platform, standalone included.
 *
 * @param uuid the UUID of the player to whom the packet will be sent
 */
fun PacketWrapper<*>.sendPacket(uuid: UUID) {
    val player = SurfApiCore.instance.getPlayer(uuid) ?: return

    packetEvents.playerManager.sendPacket(player, this)
}
