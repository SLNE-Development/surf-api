package dev.slne.surf.api.paper.server.nms.v26_4.bridges.packets

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.packets.SurfPaperNmsPacketBridges

@NmsUseWithCaution
@Suppress("ClassName")
class V26_4SurfPaperNmsPacketBridgesImpl : SurfPaperNmsPacketBridges {

    override fun createEmptyPacketOperation(): V26_4PacketOperationImpl {
        return V26_4PacketOperationImpl.empty()
    }
}
