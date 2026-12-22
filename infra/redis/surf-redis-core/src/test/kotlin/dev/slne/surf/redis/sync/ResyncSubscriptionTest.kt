package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.util.DisposableAware
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import reactor.core.Disposable
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Verifies that a finished resync leaves nothing behind in the disposables of its structure, that
 * disposing the structure disposes a resync that has not finished, and that a disposed structure
 * starts none.
 */
class ResyncSubscriptionTest {

    @Test
    fun `finished resyncs are not kept as tracked disposables`() {
        ReproRedis.Nodes().use { nodes ->
            lateinit var set: SyncSet<Int>
            nodes.connect("node-a") { set = createSyncSet(ReproRedis.uniqueId("resync")) }
            val trackedBefore = trackedDisposables(set)

            repeat(RESYNCS) { attempt ->
                requestResync(set)

                assertTrue(
                    awaitCondition { !set.isResyncPending() },
                    "control: resync ${attempt + 1} finished",
                )
            }

            assertEquals(
                trackedBefore,
                trackedDisposables(set),
                "tracked disposables after $RESYNCS finished resyncs",
            )
        }
    }

    @Test
    fun `disposing the structure disposes a resync that waits for writes to settle`() {
        ReproRedis.Nodes().use { nodes ->
            lateinit var set: SyncSet<Int>
            nodes.connect("node-a") { set = createSyncSet(ReproRedis.uniqueId("resync")) }
            openPendingWrite(set)
            requestResync(set)

            assertTrue(set.isResyncPending(), "control: the resync waits for the open write")

            (set as Disposable).dispose()

            assertFalse(set.isResyncPending(), "the waiting resync runs on after the disposal")
        }
    }

    @Test
    fun `a write that ends after the disposal starts no resync`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                lateinit var set: SyncSet<Int>
                val api = nodes.connect("node-a", redisUri = proxy.redisUri) {
                    set = createSyncSet(ReproRedis.uniqueId("resync"))
                }
                val versionKey = set.readSyncStructureField("versionKey") as String
                api.redisson.getAtomicLong(versionKey).incrementAndGet()
                val answer = proxy.holdReplyTo("EVALSHA")
                val write = thread { runBlocking { set.addAndAwait(1) } }
                assertReached(answer, "control: the write was sent")

                (set as Disposable).dispose()
                answer.release()
                write.join(5_000)

                assertFalse(write.isAlive, "control: the write ended")
                assertNull(latestResync(set), "the disposed structure started a resync")
            }
        }
    }

    private fun latestResync(structure: Any): Any? {
        return (structure.readSyncStructureField("resyncSubscription") as AtomicReference<*>).get()
    }

    private fun openPendingWrite(structure: Any) {
        (structure.readSyncStructureField("pendingWrites") as InFlightCounter).begin()
    }

    private fun requestResync(structure: Any) {
        val method = AbstractStreamSyncStructure::class.java.getDeclaredMethod("requestResync")
        method.isAccessible = true

        method.invoke(structure)
    }

    private fun trackedDisposables(structure: Any): Int {
        val field = DisposableAware::class.java.getDeclaredField("disposables")
        field.isAccessible = true

        return (field.get(structure) as Set<*>).size
    }

    private companion object {
        const val RESYNCS = 5
    }
}
