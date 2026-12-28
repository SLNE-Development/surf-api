package dev.slne.surf.api.paper.server.command

import dev.slne.surf.api.paper.command.CommandRefresh
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import org.springframework.stereotype.Component
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends the command tree on the thread of the player with a task of surf-api's [plugin]. A player
 * with a waiting task gets no second one, so the calls of one tick send one tree.
 */
@Component
internal class CommandRefresher(private val plugin: Plugin) : CommandRefresh {

    private val waiting = ConcurrentHashMap.newKeySet<UUID>()

    override fun refresh(player: Player) {
        val playerUuid = player.uniqueId
        if (!waiting.add(playerUuid)) return

        val task = player.scheduler.run(
            plugin,
            { send(player, playerUuid) },
            { waiting.remove(playerUuid) },
        )
        if (task == null) {
            waiting.remove(playerUuid)
        }
    }

    private fun send(player: Player, playerUuid: UUID) {
        waiting.remove(playerUuid)
        player.updateCommands()
    }
}
