package dev.slne.surf.api.paper.server.nms.v26_4.listener.packets.serverbound

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.server.nms.v26_4.listener.packets.V26_4NmsPacketImpl
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerCommonPacketListener

@NmsUseWithCaution
@Suppress("ClassName")
abstract class V26_4NmsServerboundPacketImpl<Nms : Packet<out ServerCommonPacketListener>>(nmsPacket: Nms) :
    V26_4NmsPacketImpl<Nms, ServerCommonPacketListener>(nmsPacket)
