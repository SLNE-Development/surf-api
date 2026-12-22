package dev.slne.surf.redis.sync

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.assertReached
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.util.ManagedRedisComponent
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import reactor.core.Disposable
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Verifies that disposing a sync structure removes its keyspace-event listeners from the Redisson
 * client, which other structures and nodes of the process share.
 */
class KeyspaceListenerDisposalTest {

    @Test
    fun `disposing every structure type leaves only the listeners of other structures`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("keyspace")
            lateinit var structures: List<Disposable>
            val api = nodes.connect("node-a") {
                structures = listOf(
                    createSyncValue(id, 0) as Disposable,
                    createSyncList<Int>(id) as Disposable,
                    createSyncMap(id, Int.serializer(), Int.serializer()) as Disposable,
                    createSyncSet<Int>(id) as Disposable,
                )
            }
            val otherApi = nodes.connect("node-b") { createSyncSet<Int>(id) }
            assertSame(api.rawRedissonReactive, otherApi.rawRedissonReactive, "control: one client")
            val before = keyspaceListenerCounts(api)
            assertTrue(
                before.values.all { count -> count > structures.size },
                "control: every structure listens: $before",
            )

            for (structure in structures) {
                structure.dispose()
            }

            assertEquals(
                before.mapValues { (_, count) -> count - structures.size },
                keyspaceListenerCounts(api),
                "keyspace-event listeners after disposing ${structures.size} structures",
            )
        }
    }

    @Test
    fun `a structure disposed while its listeners register leaves none behind`() {
        assertDisposalDuringConnectLeavesNoListener(
            reachedMessage = "control: node a subscribes the keyspace events",
            pause = { holdReplyContaining("__keyevent@*:") },
        )
    }

    @Test
    fun `a structure disposed before its listeners register leaves none behind`() {
        assertDisposalDuringConnectLeavesNoListener(
            reachedMessage = "control: node a reads its stream cursor",
            pause = { holdReplyTo("XREVRANGE") },
        )
    }

    /**
     * Disposes a set of node a while its connect is held at [pause] and asserts that none of its
     * keyspace-event listeners remains.
     *
     * Node b listens on the wakeup channel only, so node a subscribes the keyspace events itself
     * and the client stays open.
     */
    private fun assertDisposalDuringConnectLeavesNoListener(
        reachedMessage: String,
        pause: ReproRedis.ReplyHoldingProxy.() -> ReproRedis.ReplyHold,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("keyspace")
                val peer = nodes.connect("node-b", proxy.redisUri) {}
                peer.redisson
                    .getTopic("surf-redis:sync:wakeup", StringCodec.INSTANCE)
                    .addListener(String::class.java) { _, _ -> }
                val before = keyspaceListenerCounts(peer)
                lateinit var set: Any
                val hold = proxy.pause()
                val connect = thread {
                    nodes.connect("node-a", proxy.redisUri) { set = createSyncSet<Int>(id) }
                }
                assertReached(hold, reachedMessage)

                val disposal = thread { (set as ManagedRedisComponent).dispose() }
                disposal.join(500)
                hold.release()
                disposal.join(5_000)
                connect.join(5_000)

                assertFalse(disposal.isAlive, "control: the disposal ended")
                assertFalse(connect.isAlive, "control: the connect ended")
                assertTrue(
                    awaitCondition { keyspaceListenerCounts(peer) == before },
                    "keyspace-event listeners are ${keyspaceListenerCounts(peer)} instead of " +
                        "$before",
                )
            }
        }
    }

    /**
     * Counts the listeners that the client of [api] has subscribed per keyspace-event pattern.
     */
    private fun keyspaceListenerCounts(api: RedisApi): Map<String, Int> {
        return listOf("__keyevent@*:expired", "__keyevent@*:del").associateWith { pattern ->
            api.redisson.getTopic(pattern, StringCodec.INSTANCE).countListeners()
        }
    }
}
