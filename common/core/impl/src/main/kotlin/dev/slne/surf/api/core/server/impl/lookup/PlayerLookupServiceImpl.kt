package dev.slne.surf.api.core.server.impl.lookup

import com.github.benmanes.caffeine.cache.Caffeine
import com.github.benmanes.caffeine.cache.Expiry
import com.sksamuel.aedile.core.asLoadingCache
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.core.service.PlayerLookupResult
import dev.slne.surf.api.core.service.PlayerLookupService
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.springframework.stereotype.Service
import java.util.*
import kotlin.time.Duration.Companion.minutes

@Service
internal class PlayerLookupServiceImpl(
    private val http: JsonHttp,
) : PlayerLookupService {

    private val nameToUuid = Caffeine.newBuilder()
        .expireAfter(LookupExpiry<String, UUID>())
        .recordStats()
        .maximumSize(CACHE_SIZE)
        .asLoadingCache { name -> fetchUuid(name) }

    private val uuidToName = Caffeine.newBuilder()
        .expireAfter(LookupExpiry<UUID, String>())
        .recordStats()
        .maximumSize(CACHE_SIZE)
        .asLoadingCache { uuid -> fetchUsername(uuid) }

    override suspend fun lookupUsername(uuid: UUID): PlayerLookupResult<String> {
        val result = uuidToName.get(uuid)
        if (result is PlayerLookupResult.Unavailable) uuidToName.invalidate(uuid)

        return result
    }

    override suspend fun lookupUuid(username: String): PlayerLookupResult<UUID> {
        val result = nameToUuid.get(username)
        if (result is PlayerLookupResult.Unavailable) nameToUuid.invalidate(username)

        return result
    }

    override suspend fun getUsername(uuid: UUID): String? = lookupUsername(uuid).valueOrNull()

    override suspend fun getUuid(username: String): UUID? = lookupUuid(username).valueOrNull()

    override fun getCacheStats(): PlayerLookupService.CacheStats {
        val names = nameToUuid.underlying().synchronous()
        val uuids = uuidToName.underlying().synchronous()

        return PlayerLookupService.CacheStats(
            nameToUuidHitRate = names.stats().hitRate(),
            nameToUuidSize = names.estimatedSize(),
            uuidToNameHitRate = uuids.stats().hitRate(),
            uuidToNameSize = uuids.estimatedSize(),
        )
    }

    private suspend fun fetchUuid(name: String): PlayerLookupResult<UUID> {
        return fetch("UUID for username $name") {
            val segment = JsonHttp.pathSegment(name)
            firstFound(
                {
                    http.get<ProfileResponse>(
                        "https://api.mojang.com/users/profiles/minecraft/$segment",
                    )
                },
                {
                    http.get<ProfileResponse>(
                        "https://api.minecraftservices.com/minecraft/profile/lookup/name/$segment",
                    )
                },
                { http.get<ProfileResponse>("https://api.minetools.eu/uuid/$segment") },
            ) { it.id }
        }
    }

    private suspend fun fetchUsername(uuid: UUID): PlayerLookupResult<String> {
        return fetch("username for UUID $uuid") {
            val compact = UndashedUuidSerializer.format(uuid)
            firstFound(
                { http.get<ProfileResponse>("https://api.mojang.com/user/profile/$compact") },
                {
                    http.get<ProfileResponse>(
                        "https://api.minecraftservices.com/minecraft/profile/lookup/$compact",
                    )
                },
                { http.get<ProfileResponse>("https://api.minetools.eu/uuid/$compact") },
            ) { it.name }
        }
    }

    /**
     * Asks [sources] in order and returns the first value found. Mojang's 404 is final: the other
     * sources mirror its data, so they are not asked about a player Mojang does not know.
     */
    private suspend inline fun <T> firstFound(
        vararg sources: suspend () -> JsonHttp.Response<ProfileResponse>,
        extract: (ProfileResponse) -> T,
    ): PlayerLookupResult<T> {
        var last: JsonHttp.Response<ProfileResponse>? = null

        for ((index, source) in sources.withIndex()) {
            val response = source()
            response.body?.takeIf { response.isSuccess }
                ?.let { return PlayerLookupResult.Found(extract(it)) }
            if (index == 0 && response.status == HTTP_NOT_FOUND) return PlayerLookupResult.NotFound

            last = response
        }

        return failureOf(checkNotNull(last).status)
    }

    private inline fun <T> fetch(
        subject: String,
        block: () -> PlayerLookupResult<T>,
    ): PlayerLookupResult<T> {
        return try {
            block()
        } catch (exception: Exception) {
            log.atWarning()
                .withCause(exception)
                .log("Failed to look up the %s", subject)
            PlayerLookupResult.Unavailable
        }
    }

    private fun failureOf(status: Int): PlayerLookupResult<Nothing> {
        return if (status == HTTP_NOT_FOUND) {
            PlayerLookupResult.NotFound
        } else {
            PlayerLookupResult.Unavailable
        }
    }

    private fun <T> PlayerLookupResult<T>.valueOrNull(): T? {
        return (this as? PlayerLookupResult.Found)?.value
    }

    /**
     * Keeps found players for 15 minutes and unknown ones for 5.
     *
     * An unavailable result expires on creation. Caffeine applies that expiry only after the
     * loading future's waiters have resumed, so the lookup functions also invalidate the key.
     */
    private class LookupExpiry<K : Any, V> : Expiry<K, PlayerLookupResult<V>> {
        override fun expireAfterCreate(
            key: K,
            value: PlayerLookupResult<V>,
            currentTime: Long,
        ): Long {
            return when (value) {
                is PlayerLookupResult.Found -> 15.minutes.inWholeNanoseconds
                is PlayerLookupResult.NotFound -> 5.minutes.inWholeNanoseconds
                is PlayerLookupResult.Unavailable -> 0
            }
        }

        override fun expireAfterUpdate(
            key: K,
            value: PlayerLookupResult<V>,
            currentTime: Long,
            currentDuration: Long,
        ): Long = expireAfterCreate(key, value, currentTime)

        override fun expireAfterRead(
            key: K,
            value: PlayerLookupResult<V>,
            currentTime: Long,
            currentDuration: Long,
        ): Long = currentDuration
    }

    /**
     * The profile all three APIs return; Mojang and Minetools both name the fields `id` and `name`.
     */
    @Serializable
    private data class ProfileResponse(
        @Serializable(with = UndashedUuidSerializer::class) val id: UUID,
        val name: String,
    )

    /**
     * Reads and writes UUIDs without dashes, as the profile APIs use them.
     */
    private object UndashedUuidSerializer : KSerializer<UUID> {
        override val descriptor = PrimitiveSerialDescriptor("UndashedUuid", PrimitiveKind.STRING)

        override fun serialize(encoder: Encoder, value: UUID) {
            encoder.encodeString(
                format(
                    value,
                ),
            )
        }

        override fun deserialize(decoder: Decoder): UUID = parse(decoder.decodeString())

        fun format(uuid: UUID): String = uuid.toString().replace("-", "")

        private fun parse(value: String): UUID {
            return UUID.fromString(
                if ('-' in value) value
                else "${value.substring(0, 8)}-${value.substring(8, 12)}-${
                    value.substring(
                        12,
                        16,
                    )
                }-" +
                    "${value.substring(16, 20)}-${value.substring(20)}",
            )
        }
    }

    private companion object {
        val log = logger()

        const val CACHE_SIZE = 10_000L
        const val HTTP_NOT_FOUND = 404
    }
}
