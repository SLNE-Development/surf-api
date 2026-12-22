package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.map.SyncMapChange
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that an own write which Redis acknowledges as a no-op leaves the local view equal to the
 * state Redis committed.
 *
 * Redis may commit two own writes in the opposite order of their local mutations. When the write
 * that Redis commits first changes nothing there, it consumes no version, and the other write is
 * acknowledged with the version that directly follows the state both started from. The tests send
 * the second write from a listener of the first one and await its answer there, so Redis commits
 * it first.
 */
class NoOpAcknowledgementConvergenceTest {

    @Test
    fun `a remove sent from a put listener before the put converges to the committed map`() {
        withMap(Int.serializer(), VALUE) { map, remoteValue ->
            val isArmed = AtomicBoolean(true)
            map.addListener { change ->
                if (change is SyncMapChange.Put && isArmed.compareAndSet(true, false)) {
                    runBlocking { map.removeAndAwait(change.key) }
                }
            }

            map.put(KEY, VALUE)

            assertTrue(
                awaitCondition(CONVERGENCE_TIMEOUT) { remoteValue() == VALUE.toString() },
                "control: Redis committed the remove before the put",
            )

            val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                map[KEY]?.toString() == remoteValue()
            }

            assertTrue(
                converged,
                "local entry is ${map[KEY]} but Redis holds ${remoteValue()} " +
                    "$CONVERGENCE_TIMEOUT after both writes were sent",
            )
        }
    }

    @Test
    fun `a put of an equal value with a different encoding converges to the committed map`() {
        withMap(ScoredSerializer, Scored(id = 2, score = 0)) { map, remoteValue ->
            val held = Scored(id = 1, score = 10)
            val replacement = Scored(id = 1, score = 20)
            runBlocking { map.putAndAwait(KEY, held) }

            val isArmed = AtomicBoolean(true)
            map.addListener { change ->
                if (change is SyncMapChange.Put && isArmed.compareAndSet(true, false)) {
                    runBlocking { map.putAndAwait(KEY, held) }
                }
            }

            map.put(KEY, replacement)

            assertTrue(
                awaitCondition(CONVERGENCE_TIMEOUT) { remoteValue() == encoded(replacement) },
                "control: Redis committed the put of the held value before the replacement",
            )

            val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                map[KEY]?.let(::encoded) == remoteValue()
            }

            assertTrue(
                converged,
                "local entry is ${map[KEY]?.let(::encoded)} but Redis holds ${remoteValue()} " +
                    "$CONVERGENCE_TIMEOUT after both writes were sent",
            )
        }
    }

    /**
     * The inner put changes the value it replaced, which is the value of the outer put, to the
     * value it stores itself. The outer listener restores it, so the outer put sends the same
     * value whether it encodes before or after its listeners.
     */
    @Test
    fun `a put whose listener changes the detached previous value converges`() {
        withMap(BoxSerializer, Box(value = 0)) { map, remoteValue ->
            runBlocking { map.putAndAwait(KEY, Box(value = 1)) }

            val puts = AtomicInteger(0)
            map.addListener { change ->
                if (change !is SyncMapChange.Put) return@addListener

                when (puts.incrementAndGet()) {
                    1 -> {
                        runBlocking { map.putAndAwait(KEY, Box(value = 1)) }
                        change.new.value = 2
                    }

                    2 -> change.old?.value = 1
                }
            }

            map.put(KEY, Box(value = 2))

            assertTrue(
                awaitCondition(CONVERGENCE_TIMEOUT) { remoteValue() == "2" },
                "control: Redis committed the put of 2 after the put of 1",
            )

            val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                map[KEY]?.value?.toString() == remoteValue()
            }

            assertTrue(
                converged,
                "local entry is ${map[KEY]} but Redis holds ${remoteValue()} " +
                    "$CONVERGENCE_TIMEOUT after both writes were sent",
            )
        }
    }

    @Test
    fun `a put of the value the map already holds does not resync`() {
        withMap(Int.serializer(), VALUE) { map, _ ->
            runBlocking { map.putAndAwait(KEY, VALUE) }
            val epochBefore = map.resyncEpoch()

            runBlocking {
                map.putAndAwait(KEY, VALUE)
                map.putAndAwait(KEY, VALUE)
            }

            assertFalse(map.isResyncPending(), "a resync was requested by the repeated put")
            assertEquals(epochBefore, map.resyncEpoch(), "snapshots applied after the puts")
        }
    }

    /**
     * Runs [test] with a [SyncMap] of [valueSerializer] values and a reader of the raw value of
     * [KEY].
     *
     * A put and a remove of [warmUpValue] under another key load both scripts first, so that no
     * write of [test] waits for a script load.
     */
    private fun <V : Any> withMap(
        valueSerializer: KSerializer<V>,
        warmUpValue: V,
        test: (map: SyncMap<Int, V>, remoteValue: () -> String?) -> Unit,
    ) {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("no-op-ack-map")
            lateinit var map: SyncMap<Int, V>
            val api = nodes.connect("node-a") {
                map = createSyncMap(id, Int.serializer(), valueSerializer)
            }
            val dataKey = "surf-redis:sync:map:$id:snapshot"

            runBlocking {
                map.putAndAwait(WARM_UP_KEY, warmUpValue)
                map.removeAndAwait(WARM_UP_KEY)
            }

            test(map) { api.rawHashGet(dataKey, KEY.toString()) }
        }
    }

    private fun encoded(value: Scored): String = "\"${value.id}:${value.score}\""

    /**
     * A value that a listener can change after the map stored it.
     */
    private data class Box(var value: Int)

    private object BoxSerializer : KSerializer<Box> {
        override val descriptor: SerialDescriptor =
            PrimitiveSerialDescriptor("Box", PrimitiveKind.INT)

        override fun serialize(encoder: Encoder, value: Box) {
            encoder.encodeInt(value.value)
        }

        override fun deserialize(decoder: Decoder): Box = Box(decoder.decodeInt())
    }

    private companion object {
        const val KEY = 1
        const val WARM_UP_KEY = 2
        const val VALUE = 7
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
