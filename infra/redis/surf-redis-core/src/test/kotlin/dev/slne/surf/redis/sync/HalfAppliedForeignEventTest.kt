package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.repro.rawGet
import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a node converges to the state Redis committed while an event of another node is
 * half applied: the version tracker has advanced past it but the local view has not changed yet.
 *
 * A real stall of the poll in that window would block a Netty thread of the node and with it every
 * Redis command under test. The test therefore commits the foreign write directly in Redis,
 * without a stream event, and applies its event itself. The window is the decoding of the foreign
 * value.
 */
class HalfAppliedForeignEventTest {

    @Test
    fun `a getAndSetRemote applied while an older set of another node is half applied converges`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("half-applied-value")
            val serializer = HookedIntSerializer(OTHER_VALUE)
            lateinit var value: SyncValue<Int>
            val api = nodes.connect("node-a") { value = createSyncValue(id, serializer, 0) }
            val dataKey = "surf-redis:sync:value:$id:snapshot"

            runBlocking { value.getAndSetRemote(WARM_UP_VALUE) }
            api.redisson
                .getBucket<String>(dataKey, StringCodec.INSTANCE)
                .set(OTHER_VALUE.toString())
            val foreignVersion = api.redisson
                .getAtomicLong("surf-redis:sync:value:$id:version")
                .incrementAndGet()

            serializer.onNextDecode { runBlocking { value.getAndSetRemote(WARM_UP_VALUE) } }
            (value as AbstractStreamSyncStructure<*, *>).applyForeignEvent(
                type = EVENT_VALUE_SET,
                version = foreignVersion,
                origin = "another-node",
                payload = "$OTHER_VALUE\u0000$WARM_UP_VALUE",
            )

            assertEquals(
                expected = WARM_UP_VALUE.toString(),
                actual = api.rawGet(dataKey),
                message = "control: Redis committed the getAndSetRemote after the foreign set",
            )
            val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
                value.get().toString() == api.rawGet(dataKey)
            }

            assertTrue(
                converged,
                "local value is ${value.get()} but Redis holds ${api.rawGet(dataKey)} " +
                    "$CONVERGENCE_TIMEOUT after both writes were applied",
            )
        }
    }

    /**
     * An [Int] serializer that runs an action once while it decodes [hookedValue].
     */
    private class HookedIntSerializer(private val hookedValue: Int) : KSerializer<Int> {
        private val action = AtomicReference<(() -> Unit)?>(null)

        override val descriptor = PrimitiveSerialDescriptor("HookedInt", PrimitiveKind.INT)

        fun onNextDecode(hook: () -> Unit) {
            action.set(hook)
        }

        override fun serialize(encoder: Encoder, value: Int) {
            encoder.encodeInt(value)
        }

        override fun deserialize(decoder: Decoder): Int {
            val value = decoder.decodeInt()

            if (value == hookedValue) {
                action.getAndSet(null)?.invoke()
            }

            return value
        }
    }

    private companion object {
        const val WARM_UP_VALUE = 1
        const val OTHER_VALUE = 7
        const val EVENT_VALUE_SET = "S"
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
