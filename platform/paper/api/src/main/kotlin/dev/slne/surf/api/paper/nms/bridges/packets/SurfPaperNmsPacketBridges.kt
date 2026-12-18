package dev.slne.surf.api.paper.nms.bridges.packets

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.spring.surfBean
import org.jetbrains.annotations.ApiStatus

@NmsUseWithCaution
@ApiStatus.NonExtendable
interface SurfPaperNmsPacketBridges {
    fun createEmptyPacketOperation(): PacketOperation

    companion object {
        internal val instance by surfBean<SurfPaperNmsPacketBridges>()
    }
}
