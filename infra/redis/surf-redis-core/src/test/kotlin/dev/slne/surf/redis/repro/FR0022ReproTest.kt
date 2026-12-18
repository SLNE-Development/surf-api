package dev.slne.surf.redis.repro

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleSetRedisCache
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * FR-0022: verifies that `findByIndexCached` removes an id from the shared Redis index set only
 * when Redis no longer holds the element with the queried index value, even when the node's near
 * cache is stale because another node's invalidation event has not been polled yet.
 *
 * Each round uses a fresh element and index value, because a poll that delivers the invalidation
 * before the lookup would hide a regression for that round.
 */
class FR0022ReproTest {

    private object Indexes : RedisSetIndexes<String>() {
        val team by indexOne<String> { element -> element.substringAfter(':') }
    }

    @Test
    fun `findByIndexCached keeps an element another node upserted in the shared index`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("fr22-cache")
            val (api, upserting, reading) = nodes.connectTwoNodes(namespace)


            for (round in 1..ROUNDS) {
                val id = "player-$round"
                val team = "team-$round"
                val valueKey = "$namespace:{$namespace}:__val__:$id"
                val indexKey = "$namespace:{$namespace}:__idx__:team:$team"

                assertNull(runBlocking { reading.getCachedById(id) }, "no element yet")
                runBlocking { upserting.put("$id:$team") }
                assertNotNull(api.rawGet(valueKey), "control: Redis holds the upserted element")
                assertTrue(id in api.rawSet(indexKey), "control: the index set holds the id")

                val found = runBlocking { reading.findByIndexCached(Indexes.team, team) }

                assertTrue(
                    id in api.rawSet(indexKey),
                    "round $round: findByIndexCached returned $found and removed $id from the " +
                        "shared index set, which now holds ${api.rawSet(indexKey)}",
                )
            }
        }
    }

    @Test
    fun `findByIndexCached keeps an element another node moved to the index value`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("fr22-moved")
            val (api, upserting, reading) = nodes.connectTwoNodes(namespace)


            for (round in 1..ROUNDS) {
                val id = "player-$round"
                val oldTeam = "old-team-$round"
                val newTeam = "new-team-$round"
                val newIndexKey = "$namespace:{$namespace}:__idx__:team:$newTeam"

                runBlocking { upserting.put("$id:$oldTeam") }
                val cached = runBlocking { reading.getCachedById(id) }
                assertNotNull(cached, "control: reading caches the element")
                runBlocking { upserting.put("$id:$newTeam") }

                runBlocking { reading.findByIndexCached(Indexes.team, newTeam) }

                assertTrue(
                    id in api.rawSet(newIndexKey),
                    "round $round: the stale near value removed $id from the shared index set",
                )
            }
        }
    }

    @Test
    fun `findByIndexCached removes an id whose element Redis no longer holds`() {
        ReproRedis.Nodes().use { nodes ->
            val namespace = ReproRedis.uniqueId("fr22-gone")
            val (api, upserting, reading) = nodes.connectTwoNodes(namespace)


            val indexKey = "$namespace:{$namespace}:__idx__:team:team-1"
            runBlocking { upserting.put("player-1:team-1") }
            api.redisson.getBucket<String>("$namespace:{$namespace}:__val__:player-1").delete()
            assertTrue("player-1" in api.rawSet(indexKey), "control: the index set holds the id")

            val found = runBlocking { reading.findByIndexCached(Indexes.team, "team-1") }

            assertTrue(found.isEmpty(), "the element is gone from Redis")
            assertFalse("player-1" in api.rawSet(indexKey), "the dead id stays in the index")
        }
    }

    private data class TwoNodes(
        val api: RedisApi,
        val upserting: SimpleSetRedisCache<String>,
        val reading: SimpleSetRedisCache<String>,
    )

    private fun ReproRedis.Nodes.connectTwoNodes(namespace: String): TwoNodes {
        lateinit var upserting: SimpleSetRedisCache<String>
        lateinit var reading: SimpleSetRedisCache<String>

        connect(
            pluginName = "node-b",
            clientId = "node-b",
            configure = { upserting = createCache(namespace) },
        )
        val api = connect(
            pluginName = "node-a",
            clientId = "node-a",
            configure = { reading = createCache(namespace) },
        )

        return TwoNodes(api, upserting, reading)
    }

    private fun RedisApi.createCache(namespace: String): SimpleSetRedisCache<String> {
        return createSimpleSetRedisCache(
            namespace = namespace,
            serializer = String.serializer(),
            ttl = 10.minutes,
            negativeTtl = 1.minutes,
            idOf = { element -> element.substringBefore(':') },
            indexes = Indexes,
        )
    }

    private companion object {
        const val ROUNDS = 5
    }
}
