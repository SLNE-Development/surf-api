package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.packet.listener.SurfPaperPacketListenerApi
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import org.bukkit.Server
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The tour's raw packet listener, registered at most once.
 */
@OptIn(NmsUseWithCaution::class)
@SpringComponent
class TourPacketListeners(private val api: SurfPaperPacketListenerApi) {

    val listener = TourPacketListener()

    private val isRegistered = AtomicBoolean()

    fun register() {
        if (isRegistered.compareAndSet(false, true)) {
            api.registerListeners(listener)
        }
    }

    fun unregister() {
        if (isRegistered.compareAndSet(true, false)) {
            api.unregisterListeners(listener)
        }
    }
}

/**
 * `packet-listener <register|unregister|counts>`: registers or unregisters the tour's packet
 * listener, or replies with how many hotbar selections and system messages it saw as
 * `selections=<n> messages=<n>`.
 */
@SpringComponent
class PacketListenerProbe(private val listeners: TourPacketListeners) : ProbeAction {

    override val name = "packet-listener"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            when (val operation = arguments.single()) {
                "register" -> listeners.register()
                "unregister" -> listeners.unregister()
                "counts" -> Unit
                else -> throw IllegalArgumentException("no operation $operation")
            }

            "selections=${listeners.listener.selections.get()} " +
                "messages=${listeners.listener.messages.get()}"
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
