package dev.slne.surf.api.paper.scenario.owner

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.CommandSuggestionPacket
import org.springframework.stereotype.Component

/**
 * A plugin-owned `@PacketHandler` bean for command suggestions that logs when it starts and when it
 * returns.
 */
@OptIn(NmsUseWithCaution::class)
@Component
class OwnerPacketHandlers {

    private val log = logger()

    @PacketHandler
    fun onSuggest(event: PacketEvent<CommandSuggestionPacket>) {
        val command = event.packet.command

        log.atInfo()
            .log("%s %s %s", OwnerProtocol.MARKER, OwnerProtocol.HANDLER_START, command)

        log.atInfo()
            .log("%s %s %s", OwnerProtocol.MARKER, OwnerProtocol.HANDLER_END, command)
    }
}
