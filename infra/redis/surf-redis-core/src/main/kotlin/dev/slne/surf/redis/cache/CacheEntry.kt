package dev.slne.surf.redis.cache

import com.github.benmanes.caffeine.cache.Expiry
import kotlin.time.Duration

/**
 * An entry of a near cache: a value, or the remembered absence of one.
 */
internal sealed class CacheEntry<out V> {
    data class Value<V>(val value: V) : CacheEntry<V>()
    object Null : CacheEntry<Nothing>()
}

/**
 * Expiry of a near cache.
 *
 * A [CacheEntry.Value] expires [ttl] after its last access. A [CacheEntry.Null] expires
 * [negativeTtl] after it was written, and a read does not extend that; without a [negativeTtl] it
 * expires at once.
 */
internal class CacheEntryExpiry<V>(
    ttl: Duration,
    negativeTtl: Duration?,
) : Expiry<String, CacheEntry<V>> {
    private val ttlNanos = ttl.inWholeNanoseconds.coerceAtLeast(1)
    private val negativeTtlNanos = (negativeTtl?.inWholeNanoseconds ?: 0).coerceAtLeast(1)

    override fun expireAfterCreate(key: String, value: CacheEntry<V>, currentTime: Long): Long {
        return when (value) {
            is CacheEntry.Value -> ttlNanos
            CacheEntry.Null -> negativeTtlNanos
        }
    }

    override fun expireAfterUpdate(
        key: String,
        value: CacheEntry<V>,
        currentTime: Long,
        currentDuration: Long,
    ): Long {
        return expireAfterCreate(key, value, currentTime)
    }

    override fun expireAfterRead(
        key: String,
        value: CacheEntry<V>,
        currentTime: Long,
        currentDuration: Long,
    ): Long {
        return when (value) {
            is CacheEntry.Value -> ttlNanos
            CacheEntry.Null -> currentDuration
        }
    }
}
