package dev.slne.surf.redis.sync

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.set.SyncSet
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a node converges to a commit of its own that no acknowledgement reports: a write
 * that timed out before Redis ran it, or a first run whose script Redisson sent again because its
 * answer was late.
 */
class UnacknowledgedCommitConvergenceTest {

    @Test
    fun `an append that times out and commits after the resync converges`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("timed-out-append")
                lateinit var list: SyncList<Int>
                val api = nodes.connect("node-a", proxy.redisUri, retryAttempts = 0) {
                    list = createSyncList(id)
                }
                val observer = nodes.connect("observer") {}
                val dataKey = "surf-redis:sync:list:$id:snapshot"
                runBlocking { list.addAndAwait(WARM_UP_VALUE) }
                val epochBefore = list.resyncEpoch()

                val append = proxy.holdRequestContaining(LATE_VALUE.toString())
                list.add(LATE_VALUE)
                assertReached(append, "control: node a sends its append")
                api.occupyHeldConnection("$id:blocking")

                assertTrue(
                    awaitCondition(ANSWER_TIMEOUT) {
                        list.resyncEpoch() > epochBefore && !list.isResyncPending()
                    },
                    "control: the timed-out append resynced node a",
                )
                assertEquals(
                    expected = listOf(WARM_UP_VALUE.toString()),
                    actual = observer.rawList(dataKey),
                    message = "control: Redis had not run the append when node a resynced",
                )
                append.release()

                val committed = listOf(WARM_UP_VALUE, LATE_VALUE)
                assertTrue(
                    awaitCondition { observer.rawList(dataKey) == committed.map(Int::toString) },
                    "control: Redis committed the timed-out append",
                )
                assertConverged(expected = committed, timeout = FALLBACK_CONVERGENCE_TIMEOUT) {
                    list.snapshot()
                }
            }
        }
    }

    @Test
    fun `an add that Redisson sent twice converges`() {
        withList { proxy, api, list, remoteList ->
            runResent(proxy, api, list) { list.addAndAwait(RESENT_VALUE) }

            val committed = listOf(WARM_UP_VALUE, RESENT_VALUE, RESENT_VALUE)
            assertEquals(
                expected = committed.map(Int::toString),
                actual = remoteList(),
                message = "control: Redis appended twice",
            )
            assertConverged(expected = committed) { list.snapshot() }
        }
    }

    @Test
    fun `an addRemote that Redisson sent twice converges`() {
        withList { proxy, api, list, remoteList ->
            runResent(proxy, api, list) { list.addRemote(RESENT_VALUE) }

            val committed = listOf(WARM_UP_VALUE, RESENT_VALUE, RESENT_VALUE)
            assertEquals(
                expected = committed.map(Int::toString),
                actual = remoteList(),
                message = "control: Redis appended twice",
            )
            assertConverged(expected = committed) { list.snapshot() }
        }
    }

    @Test
    fun `a removeRemote that Redisson sent twice and that removed two elements converges`() {
        withList { proxy, api, list, remoteList ->
            runBlocking {
                list.addAndAwait(RESENT_VALUE)
                list.addAndAwait(RESENT_VALUE)
            }

            runResent(proxy, api, list) { list.removeRemote(RESENT_VALUE) }

            val committed = listOf(WARM_UP_VALUE)
            assertEquals(committed.map(Int::toString), remoteList(), "control: Redis removed both")
            assertConverged(expected = committed) { list.snapshot() }
        }
    }

    @Test
    fun `a resent addRemote that reports no change converges`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("resent-set-add")
                lateinit var set: SyncSet<Int>
                val api = nodes.connect("node-a", proxy.redisUri) { set = createSyncSet(id) }
                val observer = nodes.connect("observer") {}
                runBlocking { set.addAndAwait(WARM_UP_VALUE) }

                val added = runResent(proxy, api, set) { set.addRemote(RESENT_VALUE) }

                assertFalse(added, "control: the second run reports that it changed nothing")
                val committed = setOf(WARM_UP_VALUE, RESENT_VALUE)
                assertEquals(
                    expected = committed.map(Int::toString).toSet(),
                    actual = observer.rawSet("surf-redis:sync:set:$id:snapshot"),
                    message = "control: Redis committed the first run",
                )
                assertConverged(expected = committed) { set.snapshot() }
            }
        }
    }

    /**
     * Runs [test] with a [SyncList] of node a, which reaches Redis through the proxy and holds
     * [WARM_UP_VALUE], and a reader of the raw Redis list.
     */
    private fun withList(
        test: (
            proxy: ReproRedis.ReplyHoldingProxy,
            api: RedisApi,
            list: SyncList<Int>,
            remoteList: () -> List<String>,
        ) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("resent-list")
                lateinit var list: SyncList<Int>
                val api = nodes.connect("node-a", proxy.redisUri) { list = createSyncList(id) }
                val observer = nodes.connect("observer") {}
                runBlocking { list.addAndAwait(WARM_UP_VALUE) }

                test(proxy, api, list) { observer.rawList("surf-redis:sync:list:$id:snapshot") }
            }
        }
    }

    /**
     * Runs [write] of [structure] and holds the reply to its script until Redisson sent the script
     * again and [write] returned. A wakeup of another node makes the poll of [structure] read the
     * event of the first run while [write] waits.
     */
    private fun <T> runResent(
        proxy: ReproRedis.ReplyHoldingProxy,
        api: RedisApi,
        structure: Any,
        write: suspend () -> T,
    ): T {
        val versionBefore = structure.trackedVersion()
        val reply = proxy.holdReplyTo("EVALSHA")
        val result = CompletableFuture.supplyAsync { runBlocking { write() } }
        assertReached(reply, "control: node a sends its write")
        api.occupyHeldConnection(ReproRedis.uniqueId("blocking"))
        ReproRedis.wakeUp(structure)
        assertTrue(
            awaitCondition { structure.trackedVersion() > versionBefore },
            "control: node a reads the event of the first run while the write waits",
        )

        val answer = result.get(ANSWER_TIMEOUT.inWholeSeconds, TimeUnit.SECONDS)
        reply.release()

        return answer
    }

    private fun assertConverged(
        expected: Any,
        timeout: Duration = CONVERGENCE_TIMEOUT,
        local: () -> Any,
    ) {
        val converged = awaitCondition(timeout) { local() == expected }

        assertTrue(converged, "node a holds ${local()} but Redis holds $expected $timeout later")
    }

    private companion object {
        const val WARM_UP_VALUE = 1
        const val RESENT_VALUE = 5
        const val LATE_VALUE = 987_654_321
        val CONVERGENCE_TIMEOUT = 5.seconds

        /**
         * Longer than the 15 seconds after which a poll reads without a wakeup. No answer reports a
         * commit that timed out, so nothing publishes one for it.
         */
        val FALLBACK_CONVERGENCE_TIMEOUT = 20.seconds

        /**
         * Longer than the response timeout of Redisson and the delay before it sends again.
         */
        val ANSWER_TIMEOUT = 8.seconds
    }
}
