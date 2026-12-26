package dev.slne.surf.redis.cache

import org.jetbrains.annotations.ApiStatus

/**
 * A Redis-backed cache for a *set of entities* with:
 * - a primary id (idOf) to avoid duplicates (upserts instead of "append JSON to a set")
 * - optional secondary indexes (e.g. memberId -> clanIds)
 * - a local near-cache (Caffeine)
 *
 * A write wakes the other nodes over Redis Pub/Sub, and they drop the near cache entries it affects
 * at once. A wakeup can get lost, for example while a node reconnects. The node then serves the old
 * entries until its next fallback read, up to 15 seconds later.
 *
 * Note:
 * - `condition: (T) -> Boolean` can NOT be evaluated server-side, so `findCached(condition)` always
 *   scans.
 * - Index queries are fast (use Redis sets), but still validate results to self-heal stale index
 *   entries. An id leaves the shared index only when Redis itself no longer holds the element with
 *   that index value; a stale near cache entry is dropped instead.
 * - A `null` loader result of an index lookup is remembered per index value for the negative TTL of
 *   the cache, by the node that ran the loader only. Storing an element with that index value on
 *   any node makes every node forget it. A cache without a negative TTL remembers none.
 * - A stored element that cannot be decoded is a miss. Lookups log and skip it and do not refresh
 *   its TTL, so it expires unless a write replaces it.
 */
@ApiStatus.NonExtendable
interface SimpleSetRedisCache<T : Any> {

    suspend fun findCached(condition: (T) -> Boolean): Set<T>
    suspend fun getCachedById(id: String): T?
    suspend fun <V : Any> findByIndexCached(index: RedisSetIndex<T, V>, value: V): Set<T>
    suspend fun <V : Any> findFirstByIndexCached(index: RedisSetIndex<T, V>, value: V): T? {
        return findByIndexCached(index, value).firstOrNull()
    }

    /**
     * Stores [element] under its id, replacing an element with the same id.
     *
     * @return `true` if the id was not present before
     */
    suspend fun put(element: T): Boolean

    suspend fun findCachedOrLoad(condition: (T) -> Boolean, loader: suspend () -> T): T
    suspend fun <V : Any> findCachedByIndexOrLoad(
        index: RedisSetIndex<T, V>,
        value: V,
        loader: suspend () -> T,
    ): T

    /**
     * Returns the first cached element that matches [condition], or the stored result of [loader].
     *
     * A `null` result of [loader] is not remembered, because a condition has no key to remember
     * it under; use [findCachedByIndexOrLoadNullable] to remember it.
     */
    suspend fun findCachedOrLoadNullable(condition: (T) -> Boolean, loader: suspend () -> T?): T?

    /**
     * Returns the first cached element with the index [value], or the stored result of [loader].
     *
     * A `null` result of [loader] is remembered for this index value for the negative TTL, and
     * [loader] does not run again until it expires or an element with this index value is stored.
     */
    suspend fun <V : Any> findCachedByIndexOrLoadNullable(
        index: RedisSetIndex<T, V>,
        value: V,
        loader: suspend () -> T?,
    ): T?

    suspend fun removeIf(predicate: (T) -> Boolean): Boolean

    suspend fun removeById(id: String): Boolean
    suspend fun <V : Any> removeByIndex(index: RedisSetIndex<T, V>, value: V): Boolean

    suspend fun invalidateAll(): Long
    fun clearNearCacheOnly()
}