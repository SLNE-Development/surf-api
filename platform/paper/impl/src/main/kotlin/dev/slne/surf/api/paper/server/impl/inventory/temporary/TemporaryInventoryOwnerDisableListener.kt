package dev.slne.surf.api.paper.server.impl.inventory.temporary

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.event.BukkitListener
import dev.slne.surf.api.paper.inventory.temporary.TemporaryInventoryEndCause
import org.bukkit.Server
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent

/**
 * Ends the temporary inventory sessions of a plugin that is being disabled.
 *
 * A plugin is disabled when the server stops or after its enable failed. Every session of the
 * plugin ends at once in its [PluginDisableEvent], with the cause
 * [TemporaryInventoryEndCause.SHUTDOWN], and from then on the plugin cannot begin new ones. The
 * event fires before the plugin's disable phase, so the owner still receives the end event. While
 * the server stops, it fires on the main thread on Paper, and on SurfCanvas on the region shutdown
 * thread, which passes every ownership check although the region threads are already halted. A
 * plugin whose enable failed is disabled before any player joins, so it owns no session.
 */
@BukkitListener
internal class TemporaryInventoryOwnerDisableListener(
    private val sessions: TemporaryInventoryService,
    private val server: Server,
) : Listener {

    private val log = logger()

    @EventHandler
    fun onPluginDisable(event: PluginDisableEvent) {
        for (session in sessions.closeAdmission(event.plugin.name)) {
            val player = server.getPlayer(session.playerUuid) ?: continue

            endAtShutdown(player, session)
        }
    }

    private fun endAtShutdown(player: Player, session: ActiveTemporaryInventorySession) {
        try {
            sessions.end(player, TemporaryInventoryEndCause.SHUTDOWN)
        } catch (failure: Exception) {
            log.atSevere()
                .withCause(failure)
                .log("Could not end %s at shutdown.", session)
        }
    }
}
