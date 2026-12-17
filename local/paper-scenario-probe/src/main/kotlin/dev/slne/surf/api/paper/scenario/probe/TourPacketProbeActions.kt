package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import org.bukkit.Server

/**
 * `packet-listener <on|off|counts>`: switches the tour's packet listener on or off, or
 * replies with how many command suggestions and system messages it saw as
 * `suggestions=<n> messages=<n>`.
 */
@SpringComponent
class PacketListenerProbe(private val listener: TourPacketListener) : ProbeAction {

    override val name = "packet-listener"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            when (val operation = arguments.single()) {
                "on" -> listener.isActive = true
                "off" -> listener.isActive = false
                "counts" -> Unit
                else -> throw IllegalArgumentException("no operation $operation")
            }

            "suggestions=${listener.suggestions.get()} messages=${listener.messages.get()}"
        }
    }
}

/**
 * `send-text <player> <text>`: sends the player a chat message of one word.
 */
@SpringComponent
class SendTextProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
) : ProbeAction {

    override val name = "send-text"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (playerName, text) = arguments
            val player = server.onlinePlayer(playerName)

            withContext(dispatchers.entity(player)) {
                player.sendMessage(Component.text(text))
            }

            "ok"
        }
    }
}
