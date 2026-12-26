package dev.slne.surf.redis.cache

import dev.slne.surf.redis.RedisApi
import kotlinx.serialization.KSerializer
import org.jetbrains.annotations.ApiStatus

/**
 * A simple Redis-backed cache for values of type [V] parameterized by key type [K].
 *
 * Values are stored as JSON under keys that start with the namespace, which is used verbatim. A
 * configurable TTL (time-to-live) is applied to each entry. A `null` loader result is remembered
 * for the negative TTL with a sentinel marker; without a negative TTL it is not remembered.
 *
 * A stored value that cannot be decoded is a miss. It is logged and its TTL is not refreshed, so
 * the key expires unless a write replaces it.
 *
 * A write wakes the other nodes over Redis Pub/Sub, and they drop the near cache entries it affects
 * at once. A wakeup can get lost, for example while a node reconnects. The node then serves the old
 * value until its next fallback read, up to 15 seconds later.
 *
 * @param namespace String prefix that is prepended to each Redis key.
 * @param serializer [KSerializer] used to (de-)serialize values of type [V] to/from JSON.
 * @param keyToString Function that converts a key of type `K` to its String representation.
 *                    Default is `toString()`.
 * @param ttl Time-to-live for cache entries.
 * @param negativeTtl Time-to-live of a remembered `null` loader result, or `null` to remember none.
 * @param api Instance of [RedisApi] used to access Redis.
 */
@ApiStatus.NonExtendable
interface SimpleRedisCache<K : Any, V : Any> {

    /**
     * Retrieve a value from the cache.
     *
     * Returns `null` if no entry exists or if a remembered `null` marker is present, so a caller
     * cannot tell the two apart. Use [cachedOrLoadNullable] to avoid a repeated load.
     *
     * @param key The cache key.
     * @return The cached value of type [V], or `null` if absent or remembered as `null`.
     */
    suspend fun getCached(key: K): V?

    /**
     * Store a value in the cache.
     *
     * The value is serialized to JSON using the provided [KSerializer] and stored with
     * the configured TTL.
     *
     * @param key The cache key.
     * @param value The value to store.
     */
    suspend fun put(key: K, value: V)

    /**
     * Return the cached value or load it if absent.
     *
     * If no entry exists, the provided suspending `loader` is invoked, the result is cached
     * and then returned.
     *
     * @param key The cache key.
     * @param loader Suspended lambda to load the value if it is not present in the cache.
     * @return The existing or newly loaded value.
     */
    suspend fun cachedOrLoad(key: K, loader: suspend () -> V): V

    /**
     * Return the cached value or load it if absent (nullable variant).
     *
     * If the loader returns `null`, a sentinel marker is stored for the negative TTL of the cache
     * so that calls on any node do not trigger the loader again until it expires. A cache without
     * a negative TTL stores no marker. [put] and [invalidate] replace the marker.
     *
     * @param key The cache key.
     * @param loader Suspended lambda to load the nullable value if it is not present.
     * @return The existing or newly loaded value, or `null`.
     */
    suspend fun cachedOrLoadNullable(key: K, loader: suspend () -> V?): V?

    /**
     * Remove an entry from the cache.
     *
     * @param key The cache key to remove.
     * @return The number of keys removed (typically 0 or 1).
     */
    suspend fun invalidate(key: K): Long

    suspend fun invalidateAll(): Long
}