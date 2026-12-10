package dev.slne.surf.nats.client

import dev.slne.surf.nats.NatsRegistration
import dev.slne.surf.nats.PingService
import dev.slne.surf.nats.TestNats
import dev.slne.surf.nats.connection.NatsConnectionManager
import dev.slne.surf.nats.descriptor.NatsEvent
import dev.slne.surf.nats.descriptor.NatsEventDescriptor
import dev.slne.surf.nats.event.NatsListener
import dev.slne.surf.nats.test.proto.v1.Text
import kotlinx.coroutines.*
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.CompositeDecoder
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * FR-0021: `stopAccepting` dispatches the events the client already received to their listeners
 * before it closes the registrations.
 *
 * The first message blocks the dispatcher thread while it is decoded and two more queue behind it,
 * so all three are received but not yet dispatched when `stopAccepting` runs.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0021ReproTest {

    class GatedDecodeEvent : NatsEvent {
        override val natsDescriptor: NatsEventDescriptor<*> get() = NATS_DESCRIPTOR

        companion object {
            @JvmField
            val NATS_DESCRIPTOR = NatsEventDescriptor<GatedDecodeEvent>(
                "surf.nats.test.v1.Fr21GatedDecodeEvent",
                GatedDecodeSerializer,
            )
        }
    }

    /**
     * Decodes to an empty event, but only after [DecodeGate.open] was called.
     */
    object GatedDecodeSerializer : KSerializer<GatedDecodeEvent> {
        override val descriptor: SerialDescriptor =
            buildClassSerialDescriptor("surf.nats.test.v1.Fr21GatedDecodeEvent")

        override fun serialize(encoder: Encoder, value: GatedDecodeEvent) {
            encoder.beginStructure(descriptor).endStructure(descriptor)
        }

        override fun deserialize(decoder: Decoder): GatedDecodeEvent {
            DecodeGate.entered.countDown()
            check(DecodeGate.gate.await(30, TimeUnit.SECONDS)) { "decode gate never opened" }

            val structure = decoder.beginStructure(descriptor)
            while (structure.decodeElementIndex(descriptor) != CompositeDecoder.DECODE_DONE) {
                // The event has no elements
            }
            structure.endStructure(descriptor)

            return GatedDecodeEvent()
        }
    }

    object DecodeGate {
        @Volatile
        var entered = CountDownLatch(1)

        @Volatile
        var gate = CountDownLatch(1)

        fun reset() {
            entered = CountDownLatch(1)
            gate = CountDownLatch(1)
        }

        fun open() {
            gate.countDown()
        }
    }

    class CountingListener {
        val handled = AtomicInteger()

        @NatsListener
        fun on(event: GatedDecodeEvent) {
            handled.incrementAndGet()
        }
    }

    @BeforeAll
    fun connect() = runBlocking { TestNats.load() }

    @AfterAll
    fun disconnect() = runBlocking { TestNats.disable() }

    @Test
    fun `stopAccepting dispatches the events it already received`() = runBlocking {
        withBlockedDispatcher("fr21-drain") { client, listener, registration ->
            val stopping = async(Dispatchers.IO) { client.stopAccepting() }
            // Lets stopAccepting reach the dispatcher drain before the gate opens
            withContext(Dispatchers.Default) { delay(500.milliseconds) }
            assertFalse(stopping.isCompleted, "stopAccepting returned during the drain")

            DecodeGate.open()
            withContext(Dispatchers.Default) { withTimeout(20.seconds) { stopping.await() } }

            assertEquals(
                RECEIVED_COUNT,
                listener.handled.get(),
                "Events received before stopAccepting must reach the listener",
            )
            assertTrue(registration.isClosed, "stopAccepting left the registration open")
        }
    }

    @Test
    fun `registration closed during the drain receives none of the pending events`() = runBlocking {
        withBlockedDispatcher("fr21-close") { client, listener, registration ->
            val stopping = async(Dispatchers.IO) { client.stopAccepting() }
            withContext(Dispatchers.Default) { delay(500.milliseconds) }
            registration.close()

            DecodeGate.open()
            withContext(Dispatchers.Default) { withTimeout(20.seconds) { stopping.await() } }

            assertEquals(0, listener.handled.get())
        }
    }

    @Test
    fun `stopAccepting abandons a stuck dispatcher and dispatches nothing later`() = runBlocking {
        withBlockedDispatcher("fr21-stuck") { client, listener, _ ->
            val stopping = async(Dispatchers.IO) { client.stopAccepting() }
            // The default drain timeout is 10 s
            withContext(Dispatchers.Default) { withTimeout(25.seconds) { stopping.await() } }

            DecodeGate.open()
            withContext(Dispatchers.Default) { delay(500.milliseconds) }

            assertEquals(0, listener.handled.get())
        }
    }

    @Test
    fun `stopAccepting closes the services before it drains the listeners`() = runBlocking {
        withBlockedDispatcher("fr21-services") { client, _, _ ->
            val service = client.registerService(PingService::class, PongService)
            val stopping = async(Dispatchers.IO) { client.stopAccepting() }
            withContext(Dispatchers.Default) { delay(500.milliseconds) }

            assertFalse(stopping.isCompleted, "stopAccepting returned during the drain")
            assertTrue(service.isClosed, "The service kept taking requests during the drain")

            DecodeGate.open()
            withContext(Dispatchers.Default) { withTimeout(20.seconds) { stopping.await() } }
        }
    }

    /**
     * Registers a [CountingListener] on a new client, publishes [RECEIVED_COUNT] events and returns
     * to [block] once the dispatcher thread blocks on decoding the first of them. The other events
     * wait in the subscription.
     */
    private suspend fun withBlockedDispatcher(
        name: String,
        block: suspend CoroutineScope.(NatsClientImpl, CountingListener, NatsRegistration) -> Unit,
    ) {
        coroutineScope {
            DecodeGate.reset()
            val client = TestNats.client(name)

            try {
                val listener = CountingListener()
                val registration = client.registerListener(listener)

                repeat(RECEIVED_COUNT) { client.publish(GatedDecodeEvent()) }
                withContext(Dispatchers.IO) {
                    NatsConnectionManager.connection().flush(Duration.ofSeconds(5))
                }
                assertTrue(
                    withContext(Dispatchers.IO) { DecodeGate.entered.await(5, TimeUnit.SECONDS) },
                    "The dispatcher never started decoding the first event",
                )

                block(client, listener, registration)
            } finally {
                DecodeGate.open()
                client.close()
            }
        }
    }

    private object PongService : PingService {
        override suspend fun ping(): Text = Text("pong")
    }

    private companion object {
        const val RECEIVED_COUNT = 3
    }
}
