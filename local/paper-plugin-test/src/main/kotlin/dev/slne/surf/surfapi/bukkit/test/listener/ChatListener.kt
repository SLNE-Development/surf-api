package dev.slne.surf.surfapi.bukkit.test.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.SystemChatPacket
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.springframework.stereotype.Component

/**
 * Logs the system messages the server sends to a player.
 */
@Component
@OptIn(NmsUseWithCaution::class)
class ChatListener {

    @PacketHandler
    fun onSystemChat(event: PacketEvent<SystemChatPacket>) {
        log.info(
            "Player {} receives a system message: {}",
            event.player?.name,
            event.packet.content,
        )
    }

    private companion object {
        private val log = ComponentLogger.logger("TestChatListener")
    }
}
