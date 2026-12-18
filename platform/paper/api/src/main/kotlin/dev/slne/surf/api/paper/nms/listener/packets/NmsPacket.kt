package dev.slne.surf.api.paper.nms.listener.packets

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import org.jetbrains.annotations.ApiStatus

@NmsUseWithCaution
@ApiStatus.NonExtendable
interface NmsPacket {
    val packetClass: Class<*>
}
