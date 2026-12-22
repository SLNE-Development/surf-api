package dev.slne.surf.redis.cache

import dev.slne.surf.api.common.util.logger
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

private val log = logger()

/**
 * Returns [raw], the value of [redisKey], decoded with [serializer], or `null` when it cannot be
 * decoded, which is logged.
 *
 * A cache answers such a value like a miss and does not refresh its TTL, so that the key expires.
 */
internal fun <V : Any> Json.decodeCachedValue(
    serializer: KSerializer<V>,
    raw: String,
    redisKey: String,
): V? {
    return try {
        decodeFromString(serializer, raw)
    } catch (e: Exception) {
        log.atWarning()
            .withCause(e)
            .log("Unreadable cache value of '%s', treating it as a miss", redisKey)
        null
    }
}
