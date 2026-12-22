package dev.slne.surf.redis.sync

import dev.slne.surf.redis.OwnedRedisApi
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.set.SyncSetChange
import kotlinx.coroutines.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.redisson.client.RedisException
import org.redisson.client.codec.StringCodec
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that disconnecting a node ends a resync of its structure in each state in which the
 * resync can wait: for an own write to settle, for the next attempt after a failure, and with a
 * further run requested behind it.
 *
 * The tests count the snapshot reads that reach a proxy. Node b keeps the shared client open, so a
 * resync that survived the disconnect could still read.
 */
class ResyncDisposalTest {
    private val callerScope = CoroutineScope(Dispatchers.Default)

    @AfterEach
    fun cancelCallers() {
        callerScope.cancel()
    }

    @Test
    fun `disconnecting ends a resync that waits for a write to settle`() {
        withSet {
            val writeReply = proxy.holdReplyTo("EVALSHA")
            val write = callerScope.launch { set.addAndAwait(OWN) }
            assertReached(writeReply, "control: node a sends its add")
            api.occupyHeldConnection(ReproRedis.uniqueId("occupied"))
            assertTrue(
                awaitCondition { OWN.toString() in remoteSet() },
                "control: Redis committed the add",
            )
            commitHiddenElement()
            val readsBefore = snapshotReads()
            runBlocking { set.snapshotRemote() }
            Thread.sleep(SETTLE_WINDOW.inWholeMilliseconds)
            assertEquals(
                expected = readsBefore + 1,
                actual = snapshotReads(),
                message = "control: only snapshotRemote read, the resync waits for the add",
            )

            api.disconnect()
            writeReply.release()
            runBlocking { withTimeout(TIMEOUT) { write.join() } }

            assertResyncEnded()
        }
    }

    @Test
    fun `disconnecting ends the attempts of a failing resync`() {
        withSet {
            observer.redisson.getBucket<String>(dataKey, StringCodec.INSTANCE).set("no set")
            val readsBefore = snapshotReads()
            assertFailsWith<RedisException> { runBlocking { set.addAndAwait(OWN) } }
            assertTrue(
                awaitCondition { snapshotReads() >= readsBefore + 3 },
                "control: the failing resync is attempted again",
            )

            api.disconnect()

            assertNoFurtherSnapshotRead()
        }
    }

    @Test
    fun `a resync requested while one runs reads once more`() {
        withSet {
            val resyncReply = startHeldResync()
            val readsBefore = snapshotReads()
            runBlocking { set.snapshotRemote() }

            resyncReply.release()

            assertTrue(
                awaitCondition { snapshotReads() == readsBefore + 2 },
                "expected snapshotRemote and the requested run to read, but got " +
                    "${snapshotReads() - readsBefore} reads",
            )
        }
    }

    @Test
    fun `disconnecting ends a running resync and the one requested behind it`() {
        withSet {
            val resyncReply = startHeldResync()
            val readsBefore = snapshotReads()
            runBlocking { set.snapshotRemote() }
            assertEquals(
                expected = readsBefore + 1,
                actual = snapshotReads(),
                message = "control: only snapshotRemote read, the next run waits",
            )

            api.disconnect()
            resyncReply.release()

            assertResyncEnded()
        }
    }

    private fun withSet(test: SetNode.() -> Unit) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("resync-disposal")
                lateinit var set: SyncSet<Int>
                val api = nodes.connect("node-a", proxy.redisUri) { set = createSyncSet(id) }
                nodes.connect("node-b", proxy.redisUri) {}
                val observer = nodes.connect("observer") {}
                val node = SetNode(
                    proxy = proxy,
                    api = api as OwnedRedisApi,
                    observer = observer,
                    set = set,
                    id = id,
                )
                assertEquals(
                    expected = 1,
                    actual = node.snapshotReads(),
                    message = "control: the connect read one snapshot",
                )
                runBlocking { set.addAndAwait(WARM_UP) }
                set.addListener { change -> node.changes += change }

                node.test()
            }
        }
    }

    /**
     * A [set] of node a, which reaches Redis through [proxy], the [changes] its listener received
     * after the warm-up, and an [observer] that reads and changes Redis directly.
     */
    private class SetNode(
        val proxy: ReproRedis.ReplyHoldingProxy,
        val api: OwnedRedisApi,
        val observer: RedisApi,
        val set: SyncSet<Int>,
        id: String,
    ) {
        val changes = CopyOnWriteArrayList<SyncSetChange<Int>>()
        val dataKey = "surf-redis:sync:set:$id:snapshot"
        private val versionKey = "surf-redis:sync:set:$id:version"

        /**
         * The start of the arguments of a snapshot script, which alone takes two keys and names
         * the data key first.
         */
        private val snapshotArguments = "\r\n2\r\n\$${dataKey.length}\r\n$dataKey\r\n"

        fun snapshotReads(): Int = proxy.countRequestsContaining(snapshotArguments)

        fun remoteSet(): Set<String> = observer.rawSet(dataKey)

        /**
         * Adds [HIDDEN] in Redis without a stream event, so that only a snapshot brings it to
         * node a.
         */
        fun commitHiddenElement() {
            observer.commitWithoutEvent(versionKey) {
                redisson.getSet<String>(dataKey, StringCodec.INSTANCE).add(HIDDEN.toString())
            }
        }

        /**
         * Makes node a resync, because its add is not the next version of Redis, and holds the
         * reply to the snapshot of that resync.
         */
        fun startHeldResync(): ReproRedis.ReplyHold {
            commitHiddenElement()
            val resyncReply = proxy.holdReplyContaining(HIDDEN.toString())
            runBlocking { set.addAndAwait(OWN) }
            assertReached(resyncReply, "control: the resync reads its snapshot")
            api.occupyHeldConnection(ReproRedis.uniqueId("occupied"))

            return resyncReply
        }

        fun assertNoFurtherSnapshotRead() {
            val reads = snapshotReads()
            val hasReadAgain = awaitCondition(QUIET_WINDOW) { snapshotReads() > reads }

            assertFalse(hasReadAgain, "a resync read a snapshot after the disconnect")
        }

        /**
         * Asserts that no resync read or applied a snapshot after the disconnect.
         */
        fun assertResyncEnded() {
            assertNoFurtherSnapshotRead()
            assertFalse(HIDDEN in set, "node a applied a snapshot after its disconnect")
            assertEquals(
                expected = listOf<SyncSetChange<Int>>(SyncSetChange.Added(OWN)),
                actual = changes,
                message = "changes that the listener received",
            )
        }
    }

    private companion object {
        const val WARM_UP = 1
        const val OWN = 2
        const val HIDDEN = -987_654_321
        val SETTLE_WINDOW = 0.2.seconds
        val QUIET_WINDOW = 2.seconds
        val TIMEOUT = 5.seconds
    }
}
