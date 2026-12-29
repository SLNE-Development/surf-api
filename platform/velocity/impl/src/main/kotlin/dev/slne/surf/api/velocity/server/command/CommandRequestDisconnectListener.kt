package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.DisconnectEvent
import dev.slne.surf.api.velocity.event.VelocityListener

/**
 * Cancels the suggestion requests that commands of the DSL have pending for a player who leaves.
 */
@VelocityListener
internal class CommandRequestDisconnectListener(private val registrar: VelocityCommandRegistrar) {

    @Subscribe
    fun onDisconnect(event: DisconnectEvent) {
        registrar.requests.cancelAll(event.player.uniqueId)
    }
}
