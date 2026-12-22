package dev.slne.surf.redis.cache

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.rawSet
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

/**
 * Verifies that a cache treats a stored value which cannot be decoded as a miss and leaves its TTL
 * unchanged, so that the key expires.
 */
class UnreadableCacheValueTest {

    @Test
    fun `an unreadable value of a SimpleRedisCache is a miss that a load replaces`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("unreadable-cache")
            lateinit var cache: SimpleRedisCache<String, Int>
            val api = nodes.connect("node-a") { cache = createCache(namespace) }
            api.storeUnreadable(valueKey(namespace, "a"))

            assertNull(runBlocking { cache.getCached("a") })
            assertEquals(expected = 5, actual = runBlocking { cache.cachedOrLoad("a") { 5 } })
        }
    }

    @Test
    fun `reading an unreadable value of a SimpleRedisCache leaves its TTL unchanged`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("unreadable-ttl")
            lateinit var cache: SimpleRedisCache<String, Int>
            val api = nodes.connect("node-a") { cache = createCache(namespace) }
            api.storeUnreadable(valueKey(namespace, "a"))

            assertNull(runBlocking { cache.getCached("a") })

            api.assertTtlUnchanged(valueKey(namespace, "a"))
        }
    }

    @Test
    fun `an unreadable element of a SimpleSetRedisCache is a miss that keeps its TTL`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("unreadable-element")
            lateinit var cache: SimpleSetRedisCache<Int>
            val api = nodes.connect("node-a") { cache = createSetCache(namespace) }
            api.storeUnreadable(valueKey(namespace, "1"))

            assertNull(runBlocking { cache.getCachedById("1") })
            assertNull(runBlocking { cache.getCachedById("1") })

            api.assertTtlUnchanged(valueKey(namespace, "1"))
        }
    }

    @Test
    fun `a scan of a SimpleSetRedisCache skips an unreadable element and keeps its id`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("unreadable-scan")
            lateinit var cache: SimpleSetRedisCache<Int>
            val api = nodes.connect("node-a") { cache = createSetCache(namespace) }
            runBlocking { cache.put(10) }
            api.storeUnreadable(valueKey(namespace, "1"))
            val idsKey = "$namespace:{$namespace}:__ids__"
            api.redisson
                .getSet<String>(idsKey, StringCodec.INSTANCE)
                .addAll(listOf("1", "gone"))

            assertEquals(expected = setOf(10), actual = runBlocking { cache.findCached { true } })
            assertEquals(expected = setOf("1", "10"), actual = api.rawSet(idsKey))
        }
    }

    private fun RedisApi.createCache(namespace: String): SimpleRedisCache<String, Int> {
        return createSimpleRedisCache(
            namespace = namespace,
            serializer = Int.serializer(),
            ttl = 10.minutes,
            negativeTtl = 1.minutes,
        )
    }

    private fun RedisApi.createSetCache(namespace: String): SimpleSetRedisCache<Int> {
        return createSimpleSetRedisCache(
            namespace = namespace,
            serializer = Int.serializer(),
            ttl = 10.minutes,
            negativeTtl = 1.minutes,
            idOf = Int::toString,
        )
    }

    private fun valueKey(namespace: String, id: String): String {
        return "$namespace:{$namespace}:__val__:$id"
    }

    private fun RedisApi.storeUnreadable(key: String) {
        redisson.getBucket<String>(key, StringCodec.INSTANCE)
            .set("oops", STORED_TTL.toJavaDuration())
    }

    /**
     * Asserts that the TTL of [key] did not exceed [STORED_TTL] within a wait that covers an
     * asynchronous refresh.
     */
    private fun RedisApi.assertTtlUnchanged(key: String) {
        Thread.sleep(REFRESH_WAIT_MILLIS)
        val remaining = redisson.getBucket<String>(key, StringCodec.INSTANCE).remainTimeToLive()

        assertTrue(
            remaining in 1..STORED_TTL.inWholeMilliseconds,
            "the TTL of $key is $remaining ms",
        )
    }

    private companion object {
        val STORED_TTL = 60.seconds
        const val REFRESH_WAIT_MILLIS = 500L
    }
}
