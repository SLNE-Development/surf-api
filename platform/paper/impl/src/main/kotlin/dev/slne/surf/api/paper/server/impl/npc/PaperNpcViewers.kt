package dev.slne.surf.api.paper.server.impl.npc

import com.google.common.collect.MapMaker
import dev.slne.surf.api.npc.impl.body.NpcBodies
import dev.slne.surf.api.paper.event.BukkitListener
import org.bukkit.Server
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.plugin.Plugin
import java.util.*

/**
 * The players who see the body of one viewer NPC, whose entities are hidden by default.
 *
 * A rejoin brings a new [Player] object that sees neither entity, so the object that was shown the
 * body is remembered for each viewer, without keeping it alive.
 *
 * Confined to the thread that owns the body, the only one that may show or hide its entities. A
 * viewer in another region sees them once both are in one region.
 */
internal class PaperNpcViewers(
    private val server: Server,
    private val plugin: Plugin,
) {

    private val shownPlayers = MapMaker().weakValues().makeMap<UUID, Player>()

    /**
     * Shows [entities] to the online [viewers] who do not see them yet, and hides them from the
     * players who are no longer viewers.
     */
    fun update(viewers: Set<UUID>, entities: List<Entity>) {
        hideFromFormerViewers(viewers, entities)

        for (playerUuid in viewers) {
            val player = server.getPlayer(playerUuid) ?: continue
            if (shownPlayers[playerUuid] === player) continue

            for (entity in entities) {
                player.showEntity(plugin, entity)
            }

            shownPlayers[playerUuid] = player
        }
    }

    /**
     * Shows [entity], which joins the body, to the players who see the rest of it.
     */
    fun show(entity: Entity) {
        for ((playerUuid, shownPlayer) in shownPlayers) {
            val player = server.getPlayer(playerUuid) ?: continue
            if (shownPlayer === player) {
                player.showEntity(plugin, entity)
            }
        }
    }

    private fun hideFromFormerViewers(viewers: Set<UUID>, entities: List<Entity>) {
        val shownUuids = shownPlayers.keys.iterator()
        for (playerUuid in shownUuids) {
            if (playerUuid in viewers) continue

            val player = server.getPlayer(playerUuid)
            if (player != null) {
                for (entity in entities) {
                    player.hideEntity(plugin, entity)
                }
            }

            shownUuids.remove()
        }
    }
}

/**
 * Requests a flush of the NPCs a joining player is a viewer of, to show the player their bodies.
 */
@BukkitListener
internal class PaperNpcViewerListener(private val bodies: NpcBodies) : Listener {

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) {
        bodies.viewerJoined(event.player.uniqueId)
    }
}
