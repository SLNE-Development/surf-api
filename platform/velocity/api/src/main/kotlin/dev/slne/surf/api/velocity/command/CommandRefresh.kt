package dev.slne.surf.api.velocity.command

import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean

/**
 * Sends this player the command list again, so that a changed requirement shows in the client
 * without a server switch. The list keeps the commands of the backend server.
 *
 * The list is built 50 milliseconds later at the earliest, and calls until then are merged into it.
 * A call while a list is being sent leads to one more list after it. Nothing is sent to a player
 * who left.
 *
 * Any thread may call it.
 */
fun Player.refreshCommands() {
    CommandRefresh.instance.refresh(this)
}

/**
 * Calls [Player.refreshCommands] for every player of this proxy.
 */
fun ProxyServer.refreshCommands() {
    for (player in allPlayers) {
        player.refreshCommands()
    }
}

/**
 * Sends the command list of a player once, however often it is asked to at the same time.
 */
@InternalSurfApi
interface CommandRefresh {

    fun refresh(player: Player)

    /**
     * The instance of surf-api's root context.
     */
    @InternalSurfApi
    companion object {
        @InternalSurfApi
        val instance by surfBean<CommandRefresh>()
    }
}
