package dev.slne.surf.api.minestom.command

import net.minestom.server.network.ConnectionManager

/**
 * Sends every online player the commands again, so that a changed requirement shows in the clients.
 *
 * It calls `Player.refreshCommands()` for each, which on a surf server sends on the player's next
 * tick, once for calls that arrive together.
 *
 * Any thread may call it.
 */
fun ConnectionManager.refreshCommands() {
    for (player in onlinePlayers) {
        player.refreshCommands()
    }
}
