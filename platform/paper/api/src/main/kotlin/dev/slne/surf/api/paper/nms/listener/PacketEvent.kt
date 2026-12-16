package dev.slne.surf.api.paper.nms.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import org.bukkit.entity.Player
import org.jetbrains.annotations.ApiStatus

/**
 * One packet on its way through the packet handlers.
 *
 * A handler runs on the Netty event loop of the connection that carries the packet. Handlers of one
 * connection run one after another, handlers of different connections in parallel. A handler must
 * not block and must not touch world state.
 *
 * @param P the packet wrapper type the handler is registered for
 */
@NmsUseWithCaution
@ApiStatus.NonExtendable
interface PacketEvent<P : NmsPacket> {

    /**
     * The packet wrapper. Changes to it are written back to the packet that is passed on.
     */
    val packet: P

    /**
     * The player of the connection, or `null` while the connection has no player yet.
     */
    val player: Player?

    /**
     * Whether the packet is dropped after the last handler. A handler may set it back to `false`.
     */
    var isCancelled: Boolean
}
