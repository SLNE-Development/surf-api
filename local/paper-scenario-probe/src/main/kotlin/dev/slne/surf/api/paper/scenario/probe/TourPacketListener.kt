package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.packet.listener.listener.PacketListener
import dev.slne.surf.api.paper.packet.listener.listener.PacketListenerResult
import dev.slne.surf.api.paper.packet.listener.listener.annotation.ClientboundListener
import dev.slne.surf.api.paper.packet.listener.listener.annotation.ServerboundListener
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
import net.minecraft.server.level.ServerPlayer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Counts the hotbar selections and system messages that pass through it, and cancels the
 * selection of [BLOCKED_SLOT] and every message that contains [BLOCKED_TEXT].
 */
@OptIn(NmsUseWithCaution::class)
class TourPacketListener : PacketListener {

    val selections = AtomicInteger()

    val messages = AtomicInteger()

    @ServerboundListener
    fun onSelect(
        packet: ServerboundSetCarriedItemPacket,
        player: ServerPlayer,
    ): PacketListenerResult {
        selections.incrementAndGet()

        return if (packet.slot == BLOCKED_SLOT) {
            PacketListenerResult.CANCEL
        } else {
            PacketListenerResult.CONTINUE
        }
    }

    @ClientboundListener
    fun onMessage(
        packet: ClientboundSystemChatPacket,
        player: ServerPlayer,
    ): PacketListenerResult {
        messages.incrementAndGet()

        return if (BLOCKED_TEXT in packet.content.string) {
            PacketListenerResult.CANCEL
        } else {
            PacketListenerResult.CONTINUE
        }
    }

    companion object {
        const val BLOCKED_SLOT = 7
        const val BLOCKED_TEXT = "tour-blocked"
    }
}
