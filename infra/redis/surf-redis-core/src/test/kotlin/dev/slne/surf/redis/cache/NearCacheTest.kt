package dev.slne.surf.redis.cache

import com.github.benmanes.caffeine.cache.Caffeine
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NearCacheTest {

    private val cache = NearCache(Caffeine.newBuilder().build<String, CacheEntry<String>>())

    @Test
    fun `an answer is stored when nothing was invalidated since its stamp`() {
        val stamp = cache.stamp(KEY)

        cache.putUnlessInvalidated(KEY, FIRST, stamp)

        assertEquals(expected = FIRST, actual = cache.getIfPresent(KEY))
    }

    @Test
    fun `an answer is not stored when the cache was cleared since its stamp`() {
        val stamp = cache.stamp(KEY)

        cache.invalidateAll()
        cache.putUnlessInvalidated(KEY, FIRST, stamp)

        assertNull(cache.getIfPresent(KEY))
    }

    @Test
    fun `a rejected answer drops the entry of its key`() {
        val staleStamp = cache.stamp(KEY)
        cache.invalidate(KEY)
        cache.putUnlessInvalidated(KEY, FIRST, cache.stamp(KEY))

        cache.putUnlessInvalidated(KEY, SECOND, staleStamp)

        assertNull(cache.getIfPresent(KEY))
    }

    private companion object {
        const val KEY = "key"
        val FIRST = CacheEntry.Value("first")
        val SECOND = CacheEntry.Value("second")
    }
}
