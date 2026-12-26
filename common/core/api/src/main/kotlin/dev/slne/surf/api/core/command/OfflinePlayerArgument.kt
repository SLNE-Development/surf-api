package dev.slne.surf.api.core.command

import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.failTranslated
import dev.slne.surf.api.core.service.PlayerLookupResult
import dev.slne.surf.api.core.service.PlayerLookupService
import net.kyori.adventure.audience.Audience
import java.util.*

private val USERNAME_PATTERN = Regex("[A-Za-z0-9_]{1,16}")

private val DASHED_UUID_PATTERN = Regex(
    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
    RegexOption.IGNORE_CASE,
)

private const val MAX_CACHED_SUGGESTIONS = 100

/**
 * The UUID of a player, who may be offline, given by name or by the UUID itself.
 *
 * A UUID is read in its dashed form of 36 characters, a name ignoring case. Both are searched
 * among the online players of this server and the players it has cached. [PlayerLookupService]
 * looks up any other player. A player that does not exist and a lookup that no API answered fail
 * with different messages.
 *
 * Suggests the names that start with the typed text: those of the online players that the sender
 * may see, and up to 100 further cached names. A cached name says nothing about whether the player
 * is online. Only Paper hides players from a sender; Velocity and Minestom offer every online
 * player.
 */
fun offlinePlayer(): CommandArgumentType<Audience, UUID> {
    return offlinePlayer(
        lookup = { PlayerLookupService.instance },
        knownPlayers = { KnownPlayers.instance },
    )
}

/**
 * Returns [offlinePlayer] with the services that [lookup] and [knownPlayers] return.
 *
 * Both run when the command runs, so a command can be defined before surf-api's runtime has
 * loaded. [knownPlayers] also runs for every request for suggestions.
 */
internal fun offlinePlayer(
    lookup: () -> PlayerLookupService,
    knownPlayers: () -> KnownPlayers,
): CommandArgumentType<Audience, UUID> {
    return word()
        .parse { text ->
            val uuid = dashedUuidOrNull(text)

            if (uuid == null) {
                knownPlayers().uuidOf(text) ?: lookUp(lookup(), text)
            } else {
                if (!knownPlayers().isKnown(uuid)) {
                    requirePlayer(lookup(), uuid)
                }

                uuid
            }
        }
        .suggestsWith { suggestPlayers(knownPlayers()) }
}

private fun dashedUuidOrNull(text: String): UUID? {
    if (!DASHED_UUID_PATTERN.matches(text)) return null

    return UUID.fromString(text)
}

private suspend fun ArgumentContext<Audience>.requirePlayer(
    service: PlayerLookupService,
    uuid: UUID,
) {
    when (service.lookupUsername(uuid)) {
        is PlayerLookupResult.Found -> {}
        PlayerLookupResult.NotFound -> failTranslated(CommandFailureKey.UNKNOWN_PLAYER)
        PlayerLookupResult.Unavailable -> {
            failTranslated(CommandFailureKey.UNRESOLVED_PLAYER_UUID, argumentInput)
        }
    }
}

private suspend fun ArgumentContext<Audience>.lookUp(
    service: PlayerLookupService,
    name: String,
): UUID {
    val result = if (USERNAME_PATTERN.matches(name)) {
        service.lookupUuid(name)
    } else {
        PlayerLookupResult.NotFound
    }

    return when (result) {
        is PlayerLookupResult.Found -> result.value
        PlayerLookupResult.NotFound -> failTranslated(CommandFailureKey.UNKNOWN_PLAYER)
        PlayerLookupResult.Unavailable -> {
            failTranslated(CommandFailureKey.UNRESOLVED_PLAYER, argumentInput)
        }
    }
}

private fun SuggestionContext<Audience>.suggestPlayers(players: KnownPlayers) {
    val online = TreeSet(String.CASE_INSENSITIVE_ORDER)
    for (name in players.onlineNames(sender)) {
        if (name.startsWith(input, ignoreCase = true) && online.add(name)) suggest(name)
    }

    val cached = players.cachedNames()
        .asSequence()
        .filter { name -> name.startsWith(input, ignoreCase = true) && name !in online }
        .distinctBy(String::lowercase)
        .take(MAX_CACHED_SUGGESTIONS)

    for (name in cached) {
        suggest(name)
    }
}
