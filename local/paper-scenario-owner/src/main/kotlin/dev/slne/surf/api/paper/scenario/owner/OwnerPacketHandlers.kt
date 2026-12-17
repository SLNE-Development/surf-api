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
 *
 * A command that starts with [OwnerProtocol.SLOW_PREFIX] keeps the handler running for
 * [OwnerProtocol.SLOW_MILLIS], so a scenario can disable the plugin while a dispatch is in flight.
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

        if (command.startsWith(OwnerProtocol.SLOW_PREFIX)) {
            Thread.sleep(OwnerProtocol.SLOW_MILLIS)
        }

        log.atInfo()
            .log("%s %s %s", OwnerProtocol.MARKER, OwnerProtocol.HANDLER_END, command)
    }
}
