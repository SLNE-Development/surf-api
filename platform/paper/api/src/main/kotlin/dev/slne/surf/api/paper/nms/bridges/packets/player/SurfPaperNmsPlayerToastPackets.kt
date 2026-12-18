package dev.slne.surf.api.paper.nms.bridges.packets.player

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.nms.bridges.packets.player.toast.Toast
import dev.slne.surf.api.spring.surfBean
import org.jetbrains.annotations.ApiStatus

@NmsUseWithCaution
@ApiStatus.NonExtendable
interface SurfPaperNmsPlayerToastPackets {
    fun showToast(toast: Toast): PacketOperation

    companion object {
        internal val instance by surfBean<SurfPaperNmsPlayerToastPackets>()
    }
}
