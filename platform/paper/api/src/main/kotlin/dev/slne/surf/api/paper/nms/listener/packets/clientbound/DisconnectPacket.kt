package dev.slne.surf.api.paper.nms.listener.packets.clientbound

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import net.kyori.adventure.text.Component
import org.jetbrains.annotations.ApiStatus

@NmsUseWithCaution
@ApiStatus.NonExtendable
interface DisconnectPacket : NmsClientboundPacket {
    val reason: Component
}