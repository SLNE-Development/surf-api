package dev.slne.surf.redis.sync

import dev.slne.surf.redis.OwnedRedisApi
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.TransportInfo
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.commitWithoutEvent
import dev.slne.surf.redis.sync.set.SyncSet
import io.netty.channel.EventLoopGroup
import io.netty.channel.MultiThreadIoEventLoopGroup
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.redisson.client.codec.StringCodec
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a listener can disconnect its own node on every thread that invokes listeners.
 *
 * Node a is the only user of its client, so the disconnect unsubscribes and shuts the client down.
 * The changes of another node and of a resync arrive from Redis. Those tests give node a a single
 * event loop, which every reply of the node shares: a listener that ran on it could not wait for
 * the replies that the disconnect needs.
 */
@Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
class ListenerDisconnectTest {

    @Test
    fun `a listener of an own mutation disconnects its node`() {
        withSet { api, set, _ ->
            val disconnect = set.disconnectOnChange(api)

            assertTrue(set.add(ELEMENT))

            assertDisconnected(api, disconnect)
        }
    }

    @Test
    fun `a listener of a Remote mutation disconnects its node`() {
        withSet { api, set, _ ->
            val disconnect = set.disconnectOnChange(api)

            assertTrue(runBlocking { withTimeout(TIMEOUT) { set.addRemote(ELEMENT) } })

            assertDisconnected(api, disconnect)
        }
    }

    @Test
    fun `a listener of a change of another node disconnects its node`() {
        withSingleEventLoop { eventLoop ->
            withSet(eventLoop) { api, set, writer ->
                val disconnect = set.disconnectOnChange(api)

                runBlocking { writer.addAndAwait(ELEMENT) }

                assertDisconnected(api, disconnect)
            }
        }
    }

    @Test
    fun `a listener of a resync disconnects its node`() {
        withSingleEventLoop { eventLoop ->
            val id = ReproRedis.uniqueId("disconnect-resync")
            withSet(eventLoop, id) { api, set, _ ->
                ReproRedis.Nodes().use { nodes ->
                    val observer = nodes.connect("observer") {}
                    val disconnect = set.disconnectOnChange(api)
                    val dataKey = "surf-redis:sync:set:$id:snapshot"
                    observer.commitWithoutEvent("surf-redis:sync:set:$id:version") {
                        redisson.getSet<String>(dataKey, StringCodec.INSTANCE)
                            .add(ELEMENT.toString())
                    }

                    runBlocking { set.snapshotRemote() }

                    assertDisconnected(api, disconnect)
                }
            }
        }
    }

    /**
     * Registers a listener that disconnects [api] and returns the outcome of that disconnect.
     */
    private fun SyncSet<Int>.disconnectOnChange(api: OwnedRedisApi): CompletableFuture<Unit> {
        val outcome = CompletableFuture<Unit>()
        addListener {
            try {
                api.disconnect()
                outcome.complete(Unit)
            } catch (t: Throwable) {
                outcome.completeExceptionally(t)
            }
        }

        return outcome
    }

    private fun assertDisconnected(api: RedisApi, disconnect: CompletableFuture<Unit>) {
        disconnect.get(10, TimeUnit.SECONDS)

        assertFalse(api.isConnected())
    }

    private fun withSingleEventLoop(test: (EventLoopGroup) -> Unit) {
        val eventLoop = MultiThreadIoEventLoopGroup(1, TransportInfo.instance.ioHandlerFactory)

        try {
            test(eventLoop)
        } finally {
            eventLoop.shutdownGracefully(0, 1, TimeUnit.SECONDS)
        }
    }

    /**
     * Runs [test] with a set of node a, which reaches Redis through a proxy and so has a client of
     * its own, and the same set of node b, which connects to Redis directly.
     */
    private fun withSet(
        eventLoop: EventLoopGroup? = null,
        id: String = ReproRedis.uniqueId("disconnect"),
        test: (api: OwnedRedisApi, set: SyncSet<Int>, otherSet: SyncSet<Int>) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                lateinit var set: SyncSet<Int>
                lateinit var otherSet: SyncSet<Int>
                val api = nodes.connect("node-a", proxy.redisUri, eventLoopGroup = eventLoop) {
                    set = createSyncSet(id)
                }
                nodes.connect("node-b") { otherSet = createSyncSet(id) }

                test(api as OwnedRedisApi, set, otherSet)
            }
        }
    }

    private companion object {
        const val ELEMENT = 7
        val TIMEOUT = 10.seconds
    }
}
