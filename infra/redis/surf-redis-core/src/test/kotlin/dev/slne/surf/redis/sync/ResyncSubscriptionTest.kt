package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.repro.isResyncPending
import dev.slne.surf.redis.repro.readSyncStructureField
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.util.DisposableAware
import org.junit.jupiter.api.Test
import reactor.core.Disposable
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verifies that a finished resync leaves nothing behind in the disposables of its structure, and
 * that disposing the structure disposes a resync that has not finished.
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
