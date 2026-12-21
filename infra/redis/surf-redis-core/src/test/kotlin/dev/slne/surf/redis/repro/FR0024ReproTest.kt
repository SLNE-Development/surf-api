package dev.slne.surf.redis.repro

import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * FR-0024: verifies that two concurrent writes of one node leave the local view equal to the Redis
 * state when the order in which the node applied them locally differs from the commit order.
 *
 * Every round races two awaited writes of one structure on one node and then expects local view and
 * Redis to agree. The check allows a resync several seconds to settle.
 */
class FR0024ReproTest {

    @Test
    fun `concurrent sets of one SyncValue leave the local value equal to the Redis value`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("fr24-value")
            lateinit var value: SyncValue<Int>
            val api = nodes.connect("node-a") {
                value = createSyncValue(id, 0)
            }
            val dataKey = "surf-redis:sync:value:$id:snapshot"

            raceWriters(
                write = { round, writer -> runBlocking { value.setAndAwait(writer * round) } },
                verify = { round ->
                    val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                        value.get().toString() == api.rawGet(dataKey)
                    }

                    assertTrue(
                        converged,
                        "round $round: local value is ${value.get()} but Redis holds " +
                            "${api.rawGet(dataKey)} $CONVERGENCE_TIMEOUT after both writes were " +
                            "acknowledged",
                    )
                },
            )
        }
    }

    @Test
    fun `concurrent puts of one SyncMap key leave the local entry equal to the Redis entry`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("fr24-map")
            lateinit var map: SyncMap<Int, Int>
            val api = nodes.connect("node-a") {
                map = createSyncMap(id)
            }
            val dataKey = "surf-redis:sync:map:$id:snapshot"

            raceWriters(
                write = { round, writer -> runBlocking { map.putAndAwait(KEY, writer * round) } },
                verify = { round ->
                    val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                        map[KEY]?.toString() == api.rawHashGet(dataKey, KEY.toString())
                    }

                    assertTrue(
                        converged,
                        "round $round: local entry is ${map[KEY]} but Redis holds " +
                            "${api.rawHashGet(dataKey, KEY.toString())} $CONVERGENCE_TIMEOUT " +
                            "after both puts were acknowledged",
                    )
                },
            )
        }
    }

    /**
     * Runs [ROUNDS] rounds in which two threads call [write] for the writers `1` and `-1` at the
     * same instant, and calls [verify] after both calls returned.
     */
    private fun raceWriters(
        write: (round: Int, writer: Int) -> Unit,
        verify: (round: Int) -> Unit,
    ) {
        raceRounds(
            rounds = ROUNDS,
            writes = listOf(1, -1).map { writer -> { round: Int -> write(round, writer) } },
            verify = verify,
        )
    }

    private companion object {
        const val ROUNDS = 300
        const val KEY = 7
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
