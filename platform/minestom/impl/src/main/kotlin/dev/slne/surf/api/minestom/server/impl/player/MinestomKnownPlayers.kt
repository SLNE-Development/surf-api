package dev.slne.surf.api.minestom.server.impl.player

import dev.slne.surf.api.core.command.KnownPlayers
import dev.slne.surf.api.core.server.impl.lookup.LookupKnownPlayers
import net.kyori.adventure.audience.Audience
import net.minestom.server.MinecraftServer
import org.springframework.stereotype.Component
import java.util.*

/**
 * The online players of this server and the players of [lookup].
 *
 * Minestom hides no player's name from a sender.
 */
@Component
internal class MinestomKnownPlayers(private val lookup: LookupKnownPlayers) : KnownPlayers {

    override fun onlineNames(viewer: Audience): Collection<String> {
        val online = MinecraftServer.getConnectionManager().onlinePlayers

        return online.map { player -> player.username }
    }

    override fun uuidOf(name: String): UUID? {
        val player = MinecraftServer.getConnectionManager().getOnlinePlayerByUsername(name)

        return player?.uuid ?: lookup.uuidOf(name)
    }

    override fun isKnown(uuid: UUID): Boolean {
        val player = MinecraftServer.getConnectionManager().getOnlinePlayerByUuid(uuid)

        return player != null || lookup.isKnown(uuid)
    }

    override fun cachedNames(): Collection<String> = lookup.cachedNames()
}
