package dev.slne.surf.api.paper.command

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean
import org.bukkit.Server
import org.bukkit.entity.Player

/**
 * Sends this player the commands again, so that a changed requirement shows in the client.
 *
 * The refresh starts on the thread of the player in the next tick, and calls before it starts are
 * merged into it. Paper then builds the tree off that thread and sends it afterwards. Nothing
 * happens if the player left.
 *
 * Any thread may call it.
 */
fun Player.refreshCommands() {
    CommandRefresh.instance.refresh(this)
}

/**
 * Calls [Player.refreshCommands] for every online player.
 */
fun Server.refreshCommands() {
    for (player in onlinePlayers) {
        player.refreshCommands()
    }
}

/**
 * Sends the command tree of a player once per tick, however often it is asked to.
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
