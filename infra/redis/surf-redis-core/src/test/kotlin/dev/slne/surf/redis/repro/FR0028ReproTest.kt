package dev.slne.surf.redis.repro

import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FR-0028: verifies that a `SyncValue.set` that Redis commits after a set of another node leaves
 * both nodes with the committed value, although the poll of the setting node reads the earlier
 * event of the other node after the local set.
 *
 * Node A reaches Redis through a proxy that forces the interleaving: it holds the poll reply that
 * carries node B's set, A sets its value, the proxy holds the reply to A's set script, and then
 * releases the poll reply first and the reply to A's set second.
 */
class FR0028ReproTest {

    @Test
    fun `a set that commits after a remote set is not overwritten by the earlier remote event`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("fr28-value")
                lateinit var nodeA: SyncValue<Int>
                lateinit var nodeB: SyncValue<Int>

                nodes.connect("node-b") {
                    nodeB = createSyncValue(id, 0)
                }
                val apiA = nodes.connect("node-a", proxy.redisUri) {
                    nodeA = createSyncValue(id, 0)
                }
                val dataKey = "surf-redis:sync:value:$id:snapshot"

                runBlocking { nodeA.setAndAwait(WARM_UP_VALUE) }
                assertTrue(awaitCondition { nodeB.get() == WARM_UP_VALUE }, "control: B sees A")

                val remoteEvent = proxy.holdReplyContaining(REMOTE_VALUE.toString())
                runBlocking { nodeB.setAndAwait(REMOTE_VALUE) }
                assertTrue(
                    remoteEvent.reached.await(3, TimeUnit.SECONDS),
                    "control: A polls B's set within 3 s",
                )

                val localAck = proxy.holdReplyTo("EVALSHA")
                nodeA.set(LOCAL_VALUE)
                assertTrue(
                    localAck.reached.await(3, TimeUnit.SECONDS),
                    "control: A sends its set within 3 s",
                )

                remoteEvent.release()
                assertTrue(
                    awaitCondition { nodeA.trackedVersion() == REMOTE_SET_VERSION },
                    "control: A reads B's set after its own local set",
                )
                localAck.release()

                assertEquals(
                    expected = LOCAL_VALUE.toString(),
                    actual = apiA.rawGet(dataKey),
                    message = "control: Redis committed A's set last",
                )
                val converged = awaitCondition {
                    nodeA.get() == LOCAL_VALUE && nodeB.get() == LOCAL_VALUE
                }

                assertTrue(
                    converged,
                    "Redis committed $LOCAL_VALUE last, but A holds ${nodeA.get()} and B holds " +
                        "${nodeB.get()}",
                )
            }
        }
    }

    private companion object {
        const val WARM_UP_VALUE = 1
        const val REMOTE_VALUE = 987_654_321
        const val LOCAL_VALUE = 222

        /**
         * The version of the first write after the warm-up write.
         */
        const val REMOTE_SET_VERSION = 2L
    }
}
