package dev.slne.surf.redis.cache

import com.github.benmanes.caffeine.cache.Cache

/**
 * A near cache that rejects an answer of Redis which an invalidation has overtaken.
 *
 * A caller takes the [stamp] of a key before it sends its command and stores the answer with
 * [putUnlessInvalidated]. An answer that is not stored also drops the entry of the key, because a
 * write must not leave the value it replaced and no stream event of the node's own write does that.
 * Keys share a fixed number of counters, so the invalidation of one key can reject the answer for
 * another.
 *
 * Thread-safe. The check and the store of [putUnlessInvalidated] are atomic against [invalidate]
 * and [invalidateAll].
 */
internal class NearCache<V>(private val entries: Cache<String, CacheEntry<V>>) {
    private val lock = Any()
    private val keyInvalidations = LongArray(COUNTERS)
    private var clears = 0L

    fun getIfPresent(key: String): CacheEntry<V>? = entries.getIfPresent(key)

    fun stamp(key: String): Long {
        synchronized(lock) {
            return clears + keyInvalidations[counterOf(key)]
        }
    }

    fun putUnlessInvalidated(key: String, entry: CacheEntry<V>, stamp: Long) {
        synchronized(lock) {
            if (stamp(key) == stamp) {
                entries.put(key, entry)
            } else {
                entries.invalidate(key)
            }
        }
    }

    fun invalidate(key: String) {
        synchronized(lock) {
            keyInvalidations[counterOf(key)]++
            entries.invalidate(key)
        }
    }

    fun invalidateAll() {
        synchronized(lock) {
            clears++
            entries.invalidateAll()
        }
    }

    private fun counterOf(key: String): Int {
        val hash = key.hashCode()

        return (hash xor (hash ushr 16)) and (COUNTERS - 1)
    }

    private companion object {
        const val COUNTERS = 256
    }
}
