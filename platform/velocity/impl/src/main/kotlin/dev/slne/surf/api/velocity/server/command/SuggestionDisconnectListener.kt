package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.connection.DisconnectEvent
import dev.slne.surf.api.velocity.command.args.SuggestionRequests
import dev.slne.surf.api.velocity.event.VelocityListener

/**
 * Cancels the pending suggestion coroutines of a player who disconnects.
 */
@VelocityListener
internal class SuggestionDisconnectListener {

    @Subscribe
    fun onDisconnect(event: DisconnectEvent) {
        SuggestionRequests.cancelAll(event.player)
    }
}
