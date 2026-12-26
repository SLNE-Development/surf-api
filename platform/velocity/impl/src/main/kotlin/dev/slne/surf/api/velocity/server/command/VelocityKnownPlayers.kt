package dev.slne.surf.api.velocity.server.command

import dev.slne.surf.api.core.command.KnownPlayers
import dev.slne.surf.api.core.server.impl.lookup.LookupKnownPlayers
import dev.slne.surf.api.velocity.server.plugin
import net.kyori.adventure.audience.Audience
import org.springframework.stereotype.Component
import java.util.*
import kotlin.jvm.optionals.getOrNull

/**
 * The online players of the proxy and the players of [lookup].
 *
 * Velocity hides no player from a sender.
 */
@Component
internal class VelocityKnownPlayers(private val lookup: LookupKnownPlayers) : KnownPlayers {

    override fun onlineNames(viewer: Audience): Collection<String> {
        return plugin.server.allPlayers.map { player -> player.username }
    }

    override fun uuidOf(name: String): UUID? {
        return plugin.server.getPlayer(name).getOrNull()?.uniqueId ?: lookup.uuidOf(name)
    }

    override fun isKnown(uuid: UUID): Boolean {
        return plugin.server.getPlayer(uuid).isPresent || lookup.isKnown(uuid)
    }

    override fun cachedNames(): Collection<String> = lookup.cachedNames()
}
