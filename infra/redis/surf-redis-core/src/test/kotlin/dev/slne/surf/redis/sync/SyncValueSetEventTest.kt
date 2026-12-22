package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.repro.resyncEpoch
import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.redisson.api.stream.StreamMessageId
import org.redisson.api.stream.StreamRangeArgs
import org.redisson.client.codec.StringCodec
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Verifies that a SET event of a [SyncValue] carries the value it replaced when the key was
 * present, and that a node applies the event of another node only to that value.
 */
class SyncValueSetEventTest {

    @Test
    fun `set events carry the previous value when Redis held one`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("set-event")
            lateinit var value: SyncValue<Int>
            val api = nodes.connect("node-a") { value = createSyncValue(id, 0) }

            runBlocking {
                value.setAndAwait(5)
                value.setAndAwait(7)
                value.getAndSetRemote(9)
                value.compareAndSetRemote(expectedValue = 9, newValue = 11)
            }

            val stream = api.redisson.getStream<String, String>(
                "surf-redis:sync:value:$id:stream",
                StringCodec.INSTANCE,
            )
            val range = StreamRangeArgs.startId(StreamMessageId.MIN).endId(StreamMessageId.MAX)
            val payloads = stream.range(range).values.map { fields ->
                fields.getValue("M").split(DELIMITER).drop(2)
            }

            assertEquals(
                listOf(listOf("5"), listOf("7", "5"), listOf("9", "7"), listOf("11", "9")),
                payloads,
            )
        }
    }

    @Test
    fun `a set of another node that replaced another value than the node holds resyncs it`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("diverged-value")
            lateinit var value: SyncValue<Int>
            lateinit var writer: SyncValue<Int>
            nodes.connect("node-a") { value = createSyncValue(id, 0) }
            val writerApi = nodes.connect("node-b") { writer = createSyncValue(id, 0) }
            runBlocking { writer.setAndAwait(WARM_UP_VALUE) }
            assertTrue(
                awaitCondition { value.get() == WARM_UP_VALUE },
                "control: node a sees the set of node b",
            )
            val epochBefore = value.resyncEpoch()

            val dataKey = "surf-redis:sync:value:$id:snapshot"
            writerApi.redisson
                .getBucket<String>(dataKey, StringCodec.INSTANCE)
                .set(DIVERGED_VALUE.toString())
            runBlocking { writer.setAndAwait(NEW_VALUE) }

            assertTrue(
                awaitCondition { value.resyncEpoch() > epochBefore && value.get() == NEW_VALUE },
                "node a holds ${value.get()} after ${value.resyncEpoch() - epochBefore} resyncs",
            )
        }
    }

    @Test
    fun `sets of another node that replaced the held value apply without a resync`() {
        val firstWrites = listOf<suspend (SyncValue<Int>) -> Unit>(
            { value -> value.setAndAwait(FIRST_VALUE) },
            { value -> value.getAndSetRemote(FIRST_VALUE) },
            { value -> value.compareAndSetRemote(expectedValue = 0, newValue = FIRST_VALUE) },
        )
        val laterWrites = listOf<Pair<Int, suspend (SyncValue<Int>) -> Unit>>(
            2 to { value -> value.setAndAwait(2) },
            3 to { value -> value.getAndSetRemote(3) },
            4 to { value -> value.compareAndSetRemote(expectedValue = 3, newValue = 4) },
        )

        for (firstWrite in firstWrites) {
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("converged-value")
                lateinit var value: SyncValue<Int>
                lateinit var writer: SyncValue<Int>
                nodes.connect("node-a") { value = createSyncValue(id, 0) }
                nodes.connect("node-b") { writer = createSyncValue(id, 0) }
                val epochBefore = value.resyncEpoch()

                for ((expected, write) in listOf(FIRST_VALUE to firstWrite) + laterWrites) {
                    runBlocking { write(writer) }

                    assertTrue(
                        awaitCondition { value.get() == expected },
                        "node a holds ${value.get()} but node b wrote $expected",
                    )
                }

                assertEquals(epochBefore, value.resyncEpoch(), "snapshots applied by node a")
            }
        }
    }

    private companion object {
        const val DELIMITER = '\u0000'
        const val WARM_UP_VALUE = 1
        const val FIRST_VALUE = 1
        const val NEW_VALUE = 5
        const val DIVERGED_VALUE = 987_654_321
    }
}
