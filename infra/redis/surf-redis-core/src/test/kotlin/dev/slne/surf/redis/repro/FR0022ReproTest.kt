package dev.slne.surf.redis.repro

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleSetRedisCache
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes

/**
 * FR-0022: verifies that `findByIndexCached` removes an id from the shared Redis index set only
 * when Redis no longer holds the element with the queried index value, even when the node's near
 * cache is stale because another node's invalidation event has not been polled yet.
 *
 * The reading node reaches Redis through a proxy that holds back the wakeups of the upserting node,
 * because a poll that delivers the invalidation before the lookup would hide a regression.
 */
class FR0022ReproTest {

    private object Indexes : RedisSetIndexes<String>() {
        val team by indexOne<String> { element -> element.substringAfter(':') }
    }

    @Test
    fun `findByIndexCached keeps an element another node upserted in the shared index`() {
        withTwoNodes("fr22-cache") { namespace, api, upserting, reading ->
            runStaleRounds { round ->
                val id = "player-$round"
                val team = "team-$round"
                val valueKey = "$namespace:{$namespace}:__val__:$id"
                val indexKey = "$namespace:{$namespace}:__idx__:team:$team"

                assertNull(runBlocking { reading.getCachedById(id) }, "no element yet")
                runBlocking { upserting.put("$id:$team") }
                assertNotNull(api.rawGet(valueKey), "control: Redis holds the upserted element")
                assertTrue(id in api.rawSet(indexKey), "control: the index set holds the id")
                if (runBlocking { reading.getCachedById(id) } != null) {
                    return@runStaleRounds false
                }

                val found = runBlocking { reading.findByIndexCached(Indexes.team, team) }

                assertTrue(
                    id in api.rawSet(indexKey),
                    "round $round: findByIndexCached returned $found and removed $id from the " +
                        "shared index set, which now holds ${api.rawSet(indexKey)}",
                )

                true
            }
        }
    }

    @Test
    fun `findByIndexCached keeps an element another node moved to the index value`() {
        withTwoNodes("fr22-moved") { namespace, api, upserting, reading ->
            runStaleRounds { round ->
                val id = "player-$round"
                val oldTeam = "old-team-$round"
                val newTeam = "new-team-$round"
                val newIndexKey = "$namespace:{$namespace}:__idx__:team:$newTeam"

                runBlocking { upserting.put("$id:$oldTeam") }
                val cached = runBlocking { reading.getCachedById(id) }
                assertNotNull(cached, "control: reading caches the element")
                runBlocking { upserting.put("$id:$newTeam") }
                if (runBlocking { reading.getCachedById(id) } != "$id:$oldTeam") {
                    return@runStaleRounds false
                }

                runBlocking { reading.findByIndexCached(Indexes.team, newTeam) }

                assertTrue(
                    id in api.rawSet(newIndexKey),
                    "round $round: the stale near value removed $id from the shared index set",
                )

                true
            }
        }
    }

    @Test
    fun `findByIndexCached removes an id whose element Redis no longer holds`() {
        withTwoNodes("fr22-gone") { namespace, api, upserting, reading ->
            val indexKey = "$namespace:{$namespace}:__idx__:team:team-1"
            runBlocking { upserting.put("player-1:team-1") }
            api.redisson.getBucket<String>("$namespace:{$namespace}:__val__:player-1").delete()
            assertTrue("player-1" in api.rawSet(indexKey), "control: the index set holds the id")

            val found = runBlocking { reading.findByIndexCached(Indexes.team, "team-1") }

            assertTrue(found.isEmpty(), "the element is gone from Redis")
            assertFalse("player-1" in api.rawSet(indexKey), "the dead id stays in the index")
        }
    }

    /**
     * Runs [round] with rising numbers until [ROUNDS] of them returned `true`.
     *
     * A round returns `false` when node a was not stale at its control. That happens when the first
     * fallback read of node a, which comes at a random point, delivered the invalidation first.
     */
    private fun runStaleRounds(round: (number: Int) -> Boolean) {
        var staleRounds = 0

        for (number in 1..MAX_ROUNDS) {
            if (round(number)) {
                staleRounds++
            }

            if (staleRounds == ROUNDS) return
        }

        fail("node a was stale in only $staleRounds of $MAX_ROUNDS rounds")
    }

    /**
     * Runs [test] with a cache of node b that upserts and the same cache of node a, whose wakeups
     * from node b are held back. The fallback reads of node a still deliver the events.
     */
    private fun withTwoNodes(
        prefix: String,
        test: (
            namespace: String,
            api: RedisApi,
            upserting: SimpleSetRedisCache<String>,
            reading: SimpleSetRedisCache<String>,
        ) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val namespace = ReproRedis.uniqueId(prefix)
                lateinit var upserting: SimpleSetRedisCache<String>
                lateinit var reading: SimpleSetRedisCache<String>

                nodes.connect("node-b") { upserting = createCache(namespace) }
                val api = nodes.connect("node-a", proxy.redisUri) {
                    reading = createCache(namespace)
                }
                proxy.holdReplyContaining("surf-redis:sync:wakeup")

                test(namespace, api, upserting, reading)
            }
        }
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
        const val MAX_ROUNDS = 2 * ROUNDS
    }
}
