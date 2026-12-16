package dev.slne.surf.api.paper.nms.listener

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import org.jetbrains.annotations.ApiStatus

/**
 * One raw `net.minecraft` packet on its way through the packet handlers.
 *
 * @param P the raw packet type the handler is registered for
 */
@InternalSurfApi
@ApiStatus.NonExtendable
interface RawPacketEvent<P : Any> {

    /**
     * The packet that is passed on. A replacement must have the runtime class of the original.
     */
    var packet: P

    /**
     * The `ServerPlayer` of the connection, or `null` while the connection has no player yet.
     */
    val serverPlayer: Any?

    /**
     * Whether the packet is dropped after the last handler.
     */
    var isCancelled: Boolean
}
