package dev.slne.surf.api.paper.server.command

import dev.slne.surf.api.paper.event.BukkitListener
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent

/**
 * Cancels the suggestion requests of a player who leaves.
 */
@BukkitListener
internal class CommandRequestQuitListener(private val registrar: PaperCommandRegistrar) : Listener {

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        registrar.requests.cancelAll(event.player.uniqueId)
    }
}
