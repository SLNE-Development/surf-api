package dev.slne.surf.api.paper.nms.listener

import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.NmsClientboundPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.NmsServerboundPacket
import org.jetbrains.annotations.ApiStatus
import kotlin.reflect.KClass

/**
 * Registers packet handlers as lambdas.
 *
 * A handler for a packet type also receives every subtype of it, but only packets that have a
 * wrapper: a catch-all handler for [NmsServerboundPacket] or [NmsClientboundPacket] does not see
 * the packets the version module leaves unwrapped. The type bound of each function fixes the
 * direction, so a handler for the wrong direction does not compile.
 */
@NmsUseWithCaution
@ApiStatus.NonExtendable
interface SurfPaperPacketListeners {

    /**
     * Registers [handler] for serverbound packets of [packetType].
     *
     * A handler that throws drops the packet and ends the dispatch.
     */
    fun <P : NmsServerboundPacket> onServerbound(
        packetType: KClass<P>,
        priority: SurfEventPriority = SurfEventPriority.NORMAL,
        ignoreCancelled: Boolean = true,
        handler: (PacketEvent<P>) -> Unit,
    ): PacketSubscription

    /**
     * Registers [handler] for clientbound packets of [packetType].
     *
     * A handler that throws is logged, and the dispatch continues.
     */
    fun <P : NmsClientboundPacket> onClientbound(
        packetType: KClass<P>,
        priority: SurfEventPriority = SurfEventPriority.NORMAL,
        ignoreCancelled: Boolean = true,
        handler: (PacketEvent<P>) -> Unit,
    ): PacketSubscription
}

/**
 * Registers [handler] for serverbound packets of type [P].
 */
@NmsUseWithCaution
inline fun <reified P : NmsServerboundPacket> SurfPaperPacketListeners.onServerbound(
    priority: SurfEventPriority = SurfEventPriority.NORMAL,
    ignoreCancelled: Boolean = true,
    noinline handler: (PacketEvent<P>) -> Unit,
): PacketSubscription {
    return onServerbound(P::class, priority, ignoreCancelled, handler)
}

/**
 * Registers [handler] for clientbound packets of type [P].
 */
@NmsUseWithCaution
inline fun <reified P : NmsClientboundPacket> SurfPaperPacketListeners.onClientbound(
    priority: SurfEventPriority = SurfEventPriority.NORMAL,
    ignoreCancelled: Boolean = true,
    noinline handler: (PacketEvent<P>) -> Unit,
): PacketSubscription {
    return onClientbound(P::class, priority, ignoreCancelled, handler)
}
