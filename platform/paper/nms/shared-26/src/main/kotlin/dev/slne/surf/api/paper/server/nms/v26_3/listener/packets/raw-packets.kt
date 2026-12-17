package dev.slne.surf.api.paper.server.nms.v26_3.listener.packets

import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import net.minecraft.network.ClientboundPacketListener
import net.minecraft.network.ServerboundPacketListener
import net.minecraft.network.protocol.Packet
import net.minecraft.server.level.ServerPlayer
import org.springframework.core.ResolvableType

/**
 * The `ServerPlayer` of the connection, or `null` while the connection has no player yet.
 */
val RawPacketEvent<*>.nmsPlayer: ServerPlayer?
    get() = serverPlayer as ServerPlayer?

/**
 * Returns the direction of raw packets of [packetClass], read from the listener type that
 * `Packet<T>` is bound to.
 *
 * @return the direction, or `null` if the type argument is not a [ServerboundPacketListener] or
 *   [ClientboundPacketListener], or cannot be resolved for [packetClass]
 */
fun rawPacketDirectionOf(packetClass: Class<*>): PacketDirection? {
    val listener = ResolvableType.forClass(packetClass)
        .`as`(Packet::class.java)
        .resolveGeneric(0)

    return when {
        listener == null -> null
        ServerboundPacketListener::class.java.isAssignableFrom(listener) ->
            PacketDirection.SERVERBOUND

        ClientboundPacketListener::class.java.isAssignableFrom(listener) ->
            PacketDirection.CLIENTBOUND

        else -> null
    }
}
