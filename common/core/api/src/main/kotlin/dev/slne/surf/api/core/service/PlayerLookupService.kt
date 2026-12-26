package dev.slne.surf.api.core.service

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import org.jetbrains.annotations.ApiStatus
import java.util.*

/**
 * Looks up Minecraft player names and UUIDs by asking Mojang, with Minecraft Services and Minetools
 * as fallbacks.
 *
 * A bean of surf-api's root context; inject it. [lookupUuid] and [lookupUsername] tell an unknown
 * player from a lookup that no API answered; [getUuid] and [getUsername] fold both into `null`.
 *
 * Results are cached: found players for 15 minutes and unknown players for 5 minutes. An
 * unavailable result is not cached, so the next call asks the APIs again.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface PlayerLookupService {

    /**
     * Looks up the current name of the player with [uuid].
     */
    suspend fun lookupUsername(uuid: UUID): PlayerLookupResult<String>

    /**
     * Looks up the UUID of the player named [username].
     */
    suspend fun lookupUuid(username: String): PlayerLookupResult<UUID>

    /**
     * Returns the current name of the player with [uuid], or `null` if the player does not exist
     * or no API answered.
     */
    suspend fun getUsername(uuid: UUID): String?

    /**
     * Returns the UUID of the player named [username], or `null` if the player does not exist or no
     * API answered.
     */
    suspend fun getUuid(username: String): UUID?

    /**
     * Returns the hit rates and sizes of both lookup caches.
     */
    fun getCacheStats(): CacheStats

    /**
     * Hit rates and sizes of the name-to-UUID and UUID-to-name caches.
     */
    data class CacheStats(
        val nameToUuidHitRate: Double,
        val nameToUuidSize: Long,
        val uuidToNameHitRate: Double,
        val uuidToNameSize: Long,
    )

    @InternalSurfApi
    companion object {

        @InternalSurfApi
        val instance by surfBean<PlayerLookupService>()
    }
}
