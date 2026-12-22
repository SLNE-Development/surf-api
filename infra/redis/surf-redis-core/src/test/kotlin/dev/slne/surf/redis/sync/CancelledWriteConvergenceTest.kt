package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.set.SyncSet
import kotlinx.coroutines.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a write whose caller is cancelled while Redis executes it still leaves the local
 * view equal to the state Redis committed.
 *
 * Cancelling the caller does not withdraw a script that was sent, so Redis commits the write all
 * the same. The tests hold the reply to the write at a proxy and cancel the caller meanwhile.
 */
class CancelledWriteConvergenceTest {
    private val callerScope = CoroutineScope(Dispatchers.Default)

    @AfterEach
    fun cancelCallers() {
        callerScope.cancel()
    }

    /**
     * Node a applies the add of node b only after it cleared its view, although Redis committed the
     * add before the clear. Only the reconcile of the acknowledged clear repairs the view.
     */
    @Test
    fun `a cancelled clearAndAwait that Redis committed after an add of another node converges`() {
        withSet { proxy, set, otherSet, remoteSet ->
            val remoteAdd = proxy.holdReplyContaining(OTHER_VALUE.toString())
            runBlocking { otherSet.addAndAwait(OTHER_VALUE) }
            assertReached(remoteAdd, "control: node a polls the add of node b")

            val clearReply = proxy.holdReplyTo("EVALSHA")
            val clear = callerScope.launch { set.clearAndAwait() }
            assertReached(clearReply, "control: node a sends its clear")

            runBlocking { clear.cancelAndJoin() }
            remoteAdd.release()
            assertTrue(
                awaitCondition { OTHER_VALUE in set },
                "control: node a applies the add of node b after its clear",
            )
            clearReply.release()

            assertTrue(
                awaitCondition { remoteSet().isEmpty() },
                "control: Redis committed the clear of node a after the add of node b",
            )
            assertConverged(set, remoteSet)
        }
    }

    @Test
    fun `a cancelled clearRemote that Redis committed reaches the local view`() {
        withSet { proxy, set, _, remoteSet ->
            val clearReply = proxy.holdReplyTo("EVALSHA")
            val clear = callerScope.launch { set.clearRemote() }
            assertReached(clearReply, "control: node a sends its clear")
            assertTrue(
                awaitCondition { remoteSet().isEmpty() },
                "control: Redis committed the clear of node a",
            )

            clear.cancel()
            clearReply.release()
            runBlocking { clear.join() }

            assertConverged(set, remoteSet)
        }
    }

    /**
     * Redis removes the first of the two occurrences, the predicate the second one, so only the
     * resync that the removal requests repairs the list.
     */
    @Test
    fun `a cancelled removeIfAndAwait of a later duplicate occurrence converges`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("cancelled-removal")
                lateinit var list: SyncList<Int>
                nodes.connect("node-a", proxy.redisUri) { list = createSyncList(id) }
                val observer = nodes.connect("observer") {}
                val dataKey = "surf-redis:sync:list:$id:snapshot"

                runBlocking {
                    list.addAndAwait(WARM_UP_VALUE)
                    list.addAndAwait(OTHER_VALUE)
                    list.addAndAwait(WARM_UP_VALUE)
                }

                var seen = 0
                val removalReply = proxy.holdReplyTo("EVALSHA")
                val removal = callerScope.launch {
                    list.removeIfAndAwait { element -> element == WARM_UP_VALUE && ++seen == 2 }
                }
                assertReached(removalReply, "control: node a sends its removal")

                removal.cancel()
                removalReply.release()
                runBlocking { removal.join() }

                val remoteList = { observer.rawList(dataKey) }
                val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                    list.snapshot().map(Int::toString) == remoteList()
                }

                assertTrue(
                    converged,
                    "local list is ${list.snapshot()} but Redis holds ${remoteList()} " +
                        "$CONVERGENCE_TIMEOUT after the cancelled removal",
                )
            }
        }
    }

    /**
     * Runs [test] with a [SyncSet] of node a, which reaches Redis through the proxy, the same set
     * of node b and a reader of the raw Redis set. Both nodes hold [WARM_UP_VALUE].
     *
     * The reader uses the connection of node b, which no held reply blocks. Node a has loaded the
     * add and clear scripts, so that a test sends no `SCRIPT LOAD` behind a held reply.
     */
    private fun withSet(
        test: (
            proxy: ReproRedis.ReplyHoldingProxy,
            set: SyncSet<Int>,
            otherSet: SyncSet<Int>,
            remoteSet: () -> Set<String>,
        ) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("cancelled-write")
                lateinit var set: SyncSet<Int>
                lateinit var otherSet: SyncSet<Int>
                nodes.connect("node-a", proxy.redisUri) { set = createSyncSet(id) }
                val otherApi = nodes.connect("node-b") { otherSet = createSyncSet(id) }
                val dataKey = "surf-redis:sync:set:$id:snapshot"

                runBlocking {
                    set.addAndAwait(WARM_UP_VALUE)
                    set.clearAndAwait()
                    set.addAndAwait(WARM_UP_VALUE)
                }
                assertTrue(
                    awaitCondition { WARM_UP_VALUE in otherSet },
                    "control: node b sees the add of node a",
                )

                test(proxy, set, otherSet) { otherApi.rawSet(dataKey) }
            }
        }
    }

    private fun assertConverged(set: SyncSet<Int>, remoteSet: () -> Set<String>) {
        val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
            set.snapshot().map(Int::toString).toSet() == remoteSet()
        }

        assertTrue(
            converged,
            "node a holds ${set.snapshot()} but Redis holds ${remoteSet()} " +
                "$CONVERGENCE_TIMEOUT after the cancelled write",
        )
    }

    private companion object {
        const val WARM_UP_VALUE = 1
        const val OTHER_VALUE = 987_654_321
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
