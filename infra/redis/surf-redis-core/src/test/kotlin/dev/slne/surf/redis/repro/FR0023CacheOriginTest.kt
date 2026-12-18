package dev.slne.surf.redis.repro

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleRedisCache
import dev.slne.surf.redis.cache.SimpleSetRedisCache
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * FR-0023 for the caches: a cache stamps its invalidation events with an origin and ignores the
 * events of that origin, so two caches of one namespace on two [RedisApi]s of one process must
 * still invalidate each other's near entries.
 */
class FR0023CacheOriginTest {

    private object NoIndexes : RedisSetIndexes<String>()

    @Test
    fun `a simple cache drops the near entry another RedisApi overwrote`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("fr23-simple")
            lateinit var writer: SimpleRedisCache<String, String>
            lateinit var reader: SimpleRedisCache<String, String>

            nodes.connect("plugin-a") { writer = createSimpleCache(namespace) }
            nodes.connect("plugin-b") { reader = createSimpleCache(namespace) }

            runBlocking { writer.put("key", "first") }
            assertEquals("first", runBlocking { reader.getCached("key") }, "control: reader caches")
            runBlocking { writer.put("key", "second") }

            assertTrue(
                awaitCondition { runBlocking { reader.getCached("key") } == "second" },
                "the reader still serves ${runBlocking { reader.getCached("key") }} from its " +
                    "near cache after the other RedisApi overwrote the key",
            )
        }
    }

    @Test
    fun `a set cache drops the near entry another RedisApi overwrote`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("fr23-set-cache")
            lateinit var writer: SimpleSetRedisCache<String>
            lateinit var reader: SimpleSetRedisCache<String>

            nodes.connect("plugin-a") { writer = createSetCache(namespace) }
            nodes.connect("plugin-b") { reader = createSetCache(namespace) }

            runBlocking { writer.put("player:first") }
            assertEquals(
                "player:first",
                runBlocking { reader.getCachedById("player") },
                "control: reader caches",
            )
            val updated = "player:second"
            runBlocking { writer.put(updated) }

            assertTrue(
                awaitCondition { runBlocking { reader.getCachedById("player") } == updated },
                "the reader still serves ${runBlocking { reader.getCachedById("player") }} " +
                    "from its near cache after the other RedisApi overwrote the element",
            )
        }
    }

    private fun RedisApi.createSimpleCache(namespace: String): SimpleRedisCache<String, String> {
        return createSimpleRedisCache(
            namespace = namespace,
            serializer = String.serializer(),
            ttl = 10.minutes,
            negativeTtl = 1.minutes,
        )
    }

    private fun RedisApi.createSetCache(namespace: String): SimpleSetRedisCache<String> {
        return createSimpleSetRedisCache(
            namespace = namespace,
            serializer = String.serializer(),
            ttl = 10.minutes,
            negativeTtl = 1.minutes,
            idOf = { element -> element.substringBefore(':') },
            indexes = NoIndexes,
        )
    }
}
