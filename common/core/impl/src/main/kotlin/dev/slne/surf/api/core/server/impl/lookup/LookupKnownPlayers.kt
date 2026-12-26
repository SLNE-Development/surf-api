package dev.slne.surf.api.core.server.impl.lookup

import dev.slne.surf.api.core.command.KnownPlayers
import net.kyori.adventure.audience.Audience
import org.springframework.context.annotation.Fallback
import org.springframework.stereotype.Component
import java.util.*

/**
 * The players that `PlayerLookupService` has cached. It knows no online player.
 *
 * Serves a runtime without players of its own, such as a standalone application. The bean of a
 * platform takes its place and injects it for these cached players.
 */
@Component
@Fallback
class LookupKnownPlayers internal constructor(
    private val lookup: PlayerLookupServiceImpl,
) : KnownPlayers {

    override fun onlineNames(viewer: Audience): Collection<String> = emptyList()

    override fun uuidOf(name: String): UUID? {
        return lookup.cachedPlayers()
            .firstOrNull { (cachedName, _) -> cachedName.equals(name, ignoreCase = true) }
            ?.second
    }

    override fun isKnown(uuid: UUID): Boolean {
        return lookup.cachedPlayers().any { (_, cachedUuid) -> cachedUuid == uuid }
    }

    override fun cachedNames(): Collection<String> {
        return lookup.cachedPlayers()
            .map { (cachedName, _) -> cachedName }
            .toList()
    }
}
