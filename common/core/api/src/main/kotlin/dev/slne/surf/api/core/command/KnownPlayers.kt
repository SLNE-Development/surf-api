package dev.slne.surf.api.core.command

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.surfBean
import net.kyori.adventure.audience.Audience
import java.util.*

/**
 * The players this server knows without sending a request: those online and those cached.
 *
 * surf-api's root context holds one. Every function answers from memory, waits for no file or
 * request and can be called from any thread.
 */
@InternalSurfApi
interface KnownPlayers {

    /**
     * Returns the names of the online players that [viewer] may see.
     */
    fun onlineNames(viewer: Audience): Collection<String>

    /**
     * Returns the UUID of the online or cached player named [name], ignoring case, or `null` if the
     * server knows no such player.
     */
    fun uuidOf(name: String): UUID?

    /**
     * Whether the player with [uuid] is online or cached.
     */
    fun isKnown(uuid: UUID): Boolean

    /**
     * Returns the names of the cached players, possibly with duplicates. A cached name says nothing
     * about whether the player is online.
     */
    fun cachedNames(): Collection<String>

    @InternalSurfApi
    companion object {

        @InternalSurfApi
        val instance by surfBean<KnownPlayers>()
    }
}
