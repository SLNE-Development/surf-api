package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a `*Remote` write of a node and the writes around it leave the local view equal to
 * the state Redis committed.
 *
 * Redis has committed the `*Remote` write when the poll of the node reads its own event and
 * advances the version tracker, but the local view only changes when the awaiting coroutine
 * resumes. The tests stall that coroutine on a dispatcher whose only thread is blocked and write
 * meanwhile, either on the same node or on another one.
 */
class RemoteWriteConvergenceTest {

    @Test
    fun `a set while a getAndSetRemote waits to be applied is not overwritten by its event`() {
        assertSetSurvivesStalledRemoteWrite { value -> value.getAndSetRemote(REMOTE_VALUE) }
    }

    @Test
    fun `a set while a compareAndSetRemote waits to be applied is not overwritten by its event`() {
        assertSetSurvivesStalledRemoteWrite { value ->
            value.compareAndSetRemote(expectedValue = WARM_UP_VALUE, newValue = REMOTE_VALUE)
        }
    }

    @Test
    fun `an add of another node applied while a clearRemote waits is not overwritten by it`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("remote-write-set")
                lateinit var set: SyncSet<Int>
                lateinit var otherSet: SyncSet<Int>
                nodes.connect("node-a", proxy.redisUri) { set = createSyncSet(id) }
                val otherApi = nodes.connect("node-b") { otherSet = createSyncSet(id) }
                val dataKey = "surf-redis:sync:set:$id:snapshot"

                runBlocking { set.addAndAwait(WARM_UP_VALUE) }

                stallRemoteWrite(
                    proxy = proxy,
                    structure = set,
                    remoteWrite = { set.clearRemote() },
                    whileStalled = {
                        runBlocking { otherSet.addAndAwait(LOCAL_VALUE) }
                        assertTrue(
                            awaitCondition { LOCAL_VALUE in set },
                            "control: node a applied the add of node b before its clear",
                        )
                    },
                )

                assertEquals(
                    expected = setOf(LOCAL_VALUE.toString()),
                    actual = otherApi.rawSet(dataKey),
                    message = "control: Redis committed the add after the clear",
                )
                val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                    set.snapshot() == setOf(LOCAL_VALUE)
                }

                assertTrue(
                    converged,
                    "node a holds ${set.snapshot()} but Redis holds ${otherApi.rawSet(dataKey)} " +
                        "$CONVERGENCE_TIMEOUT after both writes were applied",
                )
            }
        }
    }

    @Test
    fun `a getAndSetRemote whose dispatcher rejects its resumption converges`() {
        withValue { proxy, value, remoteValue ->
            val executor = Executors.newSingleThreadExecutor()
            val reply = proxy.holdReplyTo("EVALSHA")
            val failure = AtomicReference<Throwable?>(null)
            val remote = thread(name = "remote-write") {
                val result = runCatching {
                    runBlocking(executor.asCoroutineDispatcher()) {
                        value.getAndSetRemote(REMOTE_VALUE)
                    }
                }
                failure.set(result.exceptionOrNull())
            }
            assertReached(reply, "control: node a sends its remote write")

            executor.shutdown()
            reply.release()
            remote.join()

            assertIs<CancellationException>(
                failure.get(),
                "control: the call failed because its dispatcher rejected it",
            )
            assertEquals(
                expected = REMOTE_VALUE.toString(),
                actual = remoteValue(),
                message = "control: Redis committed the getAndSetRemote",
            )
            assertConverged(value, remoteValue)
        }
    }

    /**
     * The reply to the set of the node arrives only after the `*Remote` write was applied, so the
     * acknowledged version directly follows the version the set began with.
     */
    private fun assertSetSurvivesStalledRemoteWrite(remoteWrite: suspend (SyncValue<Int>) -> Unit) {
        withValue { proxy, value, remoteValue ->
            lateinit var setReply: ReproRedis.ReplyHold

            stallRemoteWrite(
                proxy = proxy,
                structure = value,
                remoteWrite = { remoteWrite(value) },
                whileStalled = {
                    setReply = proxy.holdReplyTo("EVALSHA")
                    value.set(LOCAL_VALUE)
                    assertTrue(
                        awaitCondition { remoteValue() == LOCAL_VALUE.toString() },
                        "control: Redis committed the set after the remote write",
                    )
                },
            )
            setReply.release()

            assertConverged(value, remoteValue)
        }
    }

    /**
     * Runs [test] with a [SyncValue] of a node that reaches Redis through the proxy and a reader of
     * the raw Redis value. The value holds [WARM_UP_VALUE].
     *
     * The reader has a connection of its own, which no held reply blocks.
     */
    private fun withValue(
        test: (
            proxy: ReproRedis.ReplyHoldingProxy,
            value: SyncValue<Int>,
            remoteValue: () -> String?,
        ) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("remote-write-value")
                lateinit var value: SyncValue<Int>
                nodes.connect("node-a", proxy.redisUri) { value = createSyncValue(id, 0) }
                val observer = nodes.connect("observer") {}
                val dataKey = "surf-redis:sync:value:$id:snapshot"

                runBlocking { value.setAndAwait(WARM_UP_VALUE) }

                test(proxy, value) { observer.rawGet(dataKey) }
            }
        }
    }

    /**
     * Runs [remoteWrite], keeps its coroutine from resuming once its script is sent, calls
     * [whileStalled] after the poll of [structure] has tracked the version of the write, and then
     * lets the coroutine finish.
     */
    private fun stallRemoteWrite(
        proxy: ReproRedis.ReplyHoldingProxy,
        structure: Any,
        remoteWrite: suspend () -> Unit,
        whileStalled: () -> Unit,
    ) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { dispatcher ->
            val reply = proxy.holdReplyTo("EVALSHA")
            val resume = CountDownLatch(1)
            val remote = thread(name = "remote-write") {
                runBlocking(dispatcher) { remoteWrite() }
            }

            try {
                assertReached(reply, "control: node a sends its remote write")
                dispatcher.executor.execute { resume.await() }
                reply.release()
                ReproRedis.wakeUp(structure)
                assertTrue(
                    awaitCondition { structure.trackedVersion() == REMOTE_WRITE_VERSION },
                    "control: the poll of node a read the event of the remote write",
                )

                whileStalled()
            } finally {
                resume.countDown()
                remote.join()
            }
        }
    }

    private fun assertConverged(value: SyncValue<Int>, remoteValue: () -> String?) {
        val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
            value.get().toString() == remoteValue()
        }

        assertTrue(
            converged,
            "local value is ${value.get()} but Redis holds ${remoteValue()} " +
                "$CONVERGENCE_TIMEOUT after the writes",
        )
    }

    private companion object {
        const val WARM_UP_VALUE = 1
        const val REMOTE_VALUE = 9
        const val LOCAL_VALUE = 5

        /**
         * The version of the first write after the warm-up write.
         */
        const val REMOTE_WRITE_VERSION = 2L
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
