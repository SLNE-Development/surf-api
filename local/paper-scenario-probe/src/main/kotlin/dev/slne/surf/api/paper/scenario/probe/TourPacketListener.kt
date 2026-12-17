package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.SystemChatPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.CommandSuggestionPacket
import dev.slne.surf.api.spring.SpringComponent
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import java.util.concurrent.atomic.AtomicInteger

/**
 * Counts the command suggestions and system messages that pass through it while it is active, and
 * cancels every system message that contains [BLOCKED_TEXT].
 */
@OptIn(NmsUseWithCaution::class)
@SpringComponent
class TourPacketListener {

    val suggestions = AtomicInteger()

    val messages = AtomicInteger()

    @Volatile
    var isActive = false

    @PacketHandler
    fun onSuggest(event: PacketEvent<CommandSuggestionPacket>) {
        if (!isActive) return

        suggestions.incrementAndGet()
    }

    @PacketHandler
    fun onMessage(event: PacketEvent<SystemChatPacket>) {
        if (!isActive) return

        messages.incrementAndGet()

        val text = PlainTextComponentSerializer.plainText().serialize(event.packet.content)

        if (BLOCKED_TEXT in text) {
            event.isCancelled = true
        }
    }

    companion object {
        const val BLOCKED_TEXT = "tour-blocked"
    }
}
