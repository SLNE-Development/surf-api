package dev.slne.surf.redis.sync

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verifies that the events of the own writes of a node do not resync it, also when its poll reads
 * them before Redis acknowledged the writes.
 */
class OwnEventResyncGuardTest {

    @Test
    fun `a setAndAwait polled before its acknowledgement does not resync`() {
        assertNoResyncWhilePolled<SyncValue<Int>>(
            create = { id -> createSyncValue(id, 0) },
            warmUp = { value -> value.setAndAwait(1) },
            write = { value -> value.setAndAwait(2) },
        )
    }

    @Test
    fun `a batched removal polled before its acknowledgement does not resync`() {
        assertNoResyncWhilePolled<SyncSet<Int>>(
            create = { id -> createSyncSet(id) },
            warmUp = { set ->
                set.addAndAwait(1)
                set.addAndAwait(2)
                set.addAndAwait(3)
            },
            write = { set -> set.removeIfAndAwait { element -> element > 1 } },
        )
    }

    @Test
    fun `a getAndSetRemote polled before its acknowledgement does not resync`() {
        assertNoResyncWhilePolled<SyncValue<Int>>(
            create = { id -> createSyncValue(id, 0) },
            warmUp = { value -> value.getAndSetRemote(1) },
            write = { value -> value.getAndSetRemote(2) },
        )
    }

    @Test
    fun `an addRemote polled before its acknowledgement does not resync`() {
        assertNoResyncWhilePolled<SyncSet<Int>>(
            create = { id -> createSyncSet(id) },
            warmUp = { set -> set.addRemote(1) },
            write = { set -> set.addRemote(2) },
        )
    }

    @Test
    fun `a quiet sequence of puts does not resync`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("quiet-puts")
            lateinit var map: SyncMap<Int, Int>
            nodes.connect("node-a") { map = createSyncMap(id, Int.serializer(), Int.serializer()) }
            runBlocking { map.putAndAwait(KEY, 0) }
            val epochBefore = map.resyncEpoch()

            runBlocking {
                for (value in 1..PUTS) {
                    map.putAndAwait(KEY, value)
                }
            }

            assertFalse(map.isResyncPending(), "a resync was requested by the puts")
            assertEquals(epochBefore, map.resyncEpoch(), "snapshots applied after the puts")
        }
    }

    /**
     * Holds the reply to [write] until the poll of the structure has tracked its event, and asserts
     * that the node neither requests nor applies a snapshot.
     */
    private fun <S : Any> assertNoResyncWhilePolled(
        create: RedisApi.(id: String) -> S,
        warmUp: suspend (S) -> Unit,
        write: suspend (S) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("own-event")
                lateinit var structure: S
                val api = nodes.connect("node-a", proxy.redisUri) { structure = create(id) }
                runBlocking { warmUp(structure) }
                val epochBefore = structure.resyncEpoch()
                val versionBefore = structure.trackedVersion()

                val reply = proxy.holdReplyTo("EVALSHA")
                val result = CompletableFuture.runAsync { runBlocking { write(structure) } }
                assertReached(reply, "control: node a sends its write")
                api.occupyHeldConnection("$id:blocking")
                ReproRedis.wakeUp(structure)
                assertTrue(
                    awaitCondition { structure.trackedVersion() > versionBefore },
                    "control: node a reads its own event while the write waits",
                )
                assertFalse(structure.isResyncPending(), "the event of a write in flight resynced")
                reply.release()
                result.get(5, TimeUnit.SECONDS)

                assertFalse(structure.isResyncPending(), "a resync was requested by the write")
                assertEquals(epochBefore, structure.resyncEpoch(), "snapshots applied by the write")
            }
        }
    }

    private companion object {
        const val KEY = 1
        const val PUTS = 100
    }
}
