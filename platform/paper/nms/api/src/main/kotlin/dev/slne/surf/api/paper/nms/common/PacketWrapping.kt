package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.shared.api.util.InternalSurfApi

/**
 * Maps raw `net.minecraft` packets to the [NmsPacket] wrappers of the selected version module.
 */
@InternalSurfApi
@OptIn(NmsUseWithCaution::class)
interface PacketWrapping {

    /**
     * The wrapper type that [wrap] produces for packets of [packetClass], without creating a
     * wrapper.
     *
     * @return the wrapper type, or `null` if the packet class has no wrapper
     */
    fun wrapperType(direction: PacketDirection, packetClass: Class<*>): Class<out NmsPacket>?

    /**
     * Wraps [packet].
     *
     * @return the wrapper, or `null` if this packet instance is not wrapped
     */
    fun wrap(direction: PacketDirection, packet: Any): NmsPacket?

    /**
     * Returns the raw packet that carries the state of [wrapper].
     */
    fun unwrap(wrapper: NmsPacket): Any

    /**
     * Returns the direction of raw packets of [packetClass], or `null` if the class is neither
     * serverbound nor clientbound.
     */
    fun rawPacketDirection(packetClass: Class<*>): PacketDirection?
}
