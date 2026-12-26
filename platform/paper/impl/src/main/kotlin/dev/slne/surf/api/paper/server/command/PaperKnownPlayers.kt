package dev.slne.surf.api.paper.server.command

import dev.slne.surf.api.core.command.KnownPlayers
import dev.slne.surf.api.core.server.impl.lookup.LookupKnownPlayers
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsUserCacheBridge
import net.kyori.adventure.audience.Audience
import org.bukkit.Server
import org.bukkit.entity.Player
import org.springframework.stereotype.Component
import java.util.*

/**
 * The online players of this server, the players of its user cache and those of [lookup].
 *
 * Never reads a player file.
 */
@Component
@OptIn(NmsUseWithCaution::class)
internal class PaperKnownPlayers(
    private val server: Server,
    private val userCache: SurfPaperNmsUserCacheBridge,
    private val lookup: LookupKnownPlayers,
) : KnownPlayers {

    override fun onlineNames(viewer: Audience): Collection<String> {
        val online = server.onlinePlayers
        val visible = if (viewer is Player) {
            online.filter { player -> viewer.canSee(player) }
        } else {
            online
        }

        return visible.map { player -> player.name }
    }

    override fun uuidOf(name: String): UUID? {
        val online = server.onlinePlayers.firstOrNull { player ->
            player.name.equals(name, ignoreCase = true)
        }

        return online?.uniqueId ?: userCache.uuidOf(name) ?: lookup.uuidOf(name)
    }

    override fun isKnown(uuid: UUID): Boolean {
        return server.onlinePlayers.any { player -> player.uniqueId == uuid } ||
            userCache.contains(uuid) ||
            lookup.isKnown(uuid)
    }

    override fun cachedNames(): Collection<String> = userCache.cachedNames() + lookup.cachedNames()
}
