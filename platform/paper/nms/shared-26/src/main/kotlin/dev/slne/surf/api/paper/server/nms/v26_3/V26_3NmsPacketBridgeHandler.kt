package dev.slne.surf.api.paper.server.nms.v26_3

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.nms.common.NmsPacketBridgeHandler
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.listener.packets.NmsPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.NmsClientboundPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.NmsServerboundPacket
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry

@NmsUseWithCaution
@Suppress("ClassName")
@NmsComponent
class V26_3NmsPacketBridgeHandler(
    private val packetRegistry: V26_3PacketRegistry,
) : NmsPacketBridgeHandler {

    override fun wrapServerboundPacket(nmsPacket: Any): NmsServerboundPacket? {
        return packetRegistry.wrap(PacketDirection.SERVERBOUND, nmsPacket) as NmsServerboundPacket?
    }

    override fun wrapClientboundPacket(nmsPacket: Any): NmsClientboundPacket? {
        return packetRegistry.wrap(PacketDirection.CLIENTBOUND, nmsPacket) as NmsClientboundPacket?
    }

    override fun unwrapPacket(apiPacket: NmsPacket): Any {
        return packetRegistry.unwrap(apiPacket)
    }
}
