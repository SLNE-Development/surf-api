package dev.slne.surf.nats.rpc.payload

import dev.slne.surf.nats.TestNats
import dev.slne.surf.nats.client.NatsClientImpl
import dev.slne.surf.nats.codec.NatsCodec
import dev.slne.surf.nats.codec.NatsHeaders
import dev.slne.surf.nats.codec.header
import dev.slne.surf.nats.connection.NatsConnectionManager
import dev.slne.surf.nats.protocol.PayloadBucket
import dev.slne.surf.nats.protocol.ProtocolDefaults
import dev.slne.surf.nats.protocol.ProtocolHeaders
import dev.slne.surf.nats.registerService
import dev.slne.surf.nats.requestReply
import dev.slne.surf.nats.rpc.Answer
import dev.slne.surf.nats.rpc.MethodDescriptor
import dev.slne.surf.nats.rpc.withNatsCallTimeout
import dev.slne.surf.nats.runtime.headerLineBytes
import dev.slne.surf.nats.service
import dev.slne.surf.nats.test.proto.v1.*
import dev.slne.surf.nats.test.proto.v1.Number
import io.nats.client.Message
import io.nats.client.ObjectStore
import io.nats.client.api.ObjectStoreConfiguration
import io.nats.client.api.StorageType
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LargePayloadTest {

    class BlobImpl : BlobService {
        val calls = AtomicInteger()

        override suspend fun checksum(request: Blob): Number {
            calls.incrementAndGet()

            return Number(request.data.checksum())
        }

        override suspend fun create(request: CreateRequest): Blob = Blob(blob(request.size))

        override suspend fun echo(request: Blob): Blob = request
    }

    class FanoutImpl : BlobFanoutService {
        val received = Channel<ByteArray>(Channel.UNLIMITED)

        override suspend fun push(request: Blob) {
            received.send(request.data)
        }

        override suspend fun find(request: CreateRequest): Answer<Blob> {
            return Answer.Known(Blob(blob(request.size)))
        }
    }

    internal class Fixture(val client: NatsClientImpl, val blobs: BlobService, val impl: BlobImpl)

    private var clientCounter = 0

    @BeforeAll
    fun connect() = runBlocking { TestNats.load() }

    @AfterAll
    fun disconnect() = runBlocking { TestNats.disable() }

    @Test
    fun `large request roundtrips and the request object is deleted`() = withService {
        val data = blob(LARGE)
        val before = liveObjects()

        assertEquals(Number(data.checksum()), blobs.checksum(Blob(data)))
        assertEquals(before, liveObjects(), "request object must be deleted by the responder")
    }

    @Test
    fun `large result roundtrips and the reply object is deleted`() = withService {
        val before = liveObjects()

        assertContentEquals(blob(LARGE), blobs.create(CreateRequest(LARGE)).data)
        assertEquals(before, liveObjects(), "reply object must be deleted by the caller")
    }

    @Test
    fun `large request and large result in one call`() = withService {
        val data = blob(LARGE)
        val before = liveObjects()

        assertEquals(Blob(data), blobs.echo(Blob(data)))
        assertEquals(before, liveObjects())
    }

    @Test
    fun `small payloads are sent inline`() = withService {
        val method = method("echo")
        val headers = NatsHeaders.base("external")
        val body = NatsCodec.encode(Blob.serializer(), Blob(blob(1_000)))

        val reply = requestReply(method.subject, headers, body)

        assertNull(reply.headers.getFirst(ProtocolHeaders.PAYLOAD_REF))
        val contentType = reply.headers.getFirst(ProtocolHeaders.CONTENT_TYPE)
        assertContentEquals(
            blob(1_000),
            NatsCodec.decode(Blob.serializer(), reply.data, contentType).data,
        )
    }

    @Test
    fun `requests are offloaded exactly above the reserved payload size`() = runTest(timeout = 2.minutes) {
        withContext(Dispatchers.Default) {
            TestNats.client("rpc-payload-${clientCounter++}").use { client ->
                val subject = client.serviceDescriptor(BlobService::class.java)
                    .methods.single { it.kotlinName == "checksum" }
                    .subject
                val connection = NatsConnectionManager.connection()
                val requests = Channel<Message>(Channel.UNLIMITED)
                val dispatcher = connection.createDispatcher { request ->
                    requests.trySend(request)
                    val reply = NatsCodec.encode(Number.serializer(), Number(0))
                    connection.publish(request.replyTo, NatsHeaders.base("external"), reply)
                }
                dispatcher.subscribe(subject)
                connection.flush(Duration.ofSeconds(5))

                try {
                    // Headers at the size check: the base headers and the Surf-Deadline line (13
                    // digits)
                    val headerBytes = client.headers().serializedLength() +
                        headerLineBytes(ProtocolHeaders.DEADLINE, "0".repeat(13))
                    val reserve = ProtocolDefaults.PAYLOAD_REF_RESERVE
                    val maxBody = (connection.maxPayload - headerBytes - reserve).toInt()
                    // Blob(data) is the field tag, a 3-byte length varint and the data
                    val atThreshold = maxBody - 4

                    client.service<BlobService>().checksum(Blob(blob(atThreshold)))
                    client.service<BlobService>().checksum(Blob(blob(atThreshold + 1)))

                    val inline = requests.receive()
                    assertNull(inline.header(ProtocolHeaders.PAYLOAD_REF))
                    assertEquals(maxBody, inline.data.size)

                    val offloaded = requests.receive()
                    val name = assertNotNull(offloaded.header(ProtocolHeaders.PAYLOAD_REF))
                    assertEquals(0, offloaded.data.size)
                    store().delete(name)
                } finally {
                    connection.closeDispatcher(dispatcher)
                }
            }
        }
    }

    @Test
    fun `offloaded reply carries only a reference`() = withService {
        val method = method("create")
        val headers = NatsHeaders.base("external")
        val body = NatsCodec.encode(CreateRequest.serializer(), CreateRequest(LARGE))

        val reply = requestReply(method.subject, headers, body, Duration.ofSeconds(30))

        assertNull(reply.headers.getFirst(ProtocolHeaders.ERROR), reply.data.decodeToString())
        assertNotNull(reply.headers.getFirst(ProtocolHeaders.PAYLOAD_REF))
        assertEquals(0, reply.data.size)

        val data = PayloadStore.resolve(reply, PayloadBucket.TRANSIENT, delete = true)
        val contentType = reply.headers.getFirst(ProtocolHeaders.CONTENT_TYPE)
        assertContentEquals(
            blob(LARGE),
            NatsCodec.decode(Blob.serializer(), data, contentType).data,
        )
    }

    @Test
    fun `fan-out payload is shared by all receivers and not deleted`() = withService {
        val impl = FanoutImpl()
        client.registerService<BlobFanoutService>(impl)
        val method = client.serviceDescriptor(BlobFanoutService::class.java).methods.single {
            it.kotlinName == "push"
        }

        val connection = NatsConnectionManager.connection()
        val other = connection.subscribe(method.subject)
        connection.flush(Duration.ofSeconds(5))

        val data = blob(LARGE)
        val before = liveObjects()

        try {
            client.service<BlobFanoutService>().push(Blob(data))

            assertContentEquals(data, withTimeout(30.seconds) { impl.received.receive() })

            val message = assertNotNull(
                other.nextMessage(Duration.ofSeconds(30)),
                "other receiver got nothing",
            )
            val name = assertNotNull(message.headers.getFirst(ProtocolHeaders.PAYLOAD_REF))
            val request = method.decodeRequest(
                PayloadStore.resolve(message, PayloadBucket.TRANSIENT, delete = false),
                message.headers.getFirst(ProtocolHeaders.CONTENT_TYPE),
            )
            assertContentEquals(data, (request as Blob).data)

            assertEquals(
                before + name,
                liveObjects(),
                "fan-out object must stay until the bucket TTL",
            )
            store().delete(name)
        } finally {
            other.unsubscribe()
        }
    }

    @Test
    fun `large ALL_INSTANCES answer is resolved and deleted`() = withService {
        client.registerService<BlobFanoutService>(FanoutImpl())
        val before = liveObjects()

        val answer = withNatsCallTimeout(30.seconds) {
            client.service<BlobFanoutService>().find(
                CreateRequest(LARGE),
            )
        }

        val value = assertIs<Answer.Known<Blob>>(answer).value
        assertContentEquals(blob(LARGE), value.data)
        assertEquals(before, liveObjects())
    }

    @Test
    fun `timeout above the payload TTL fails before sending`() = withService {
        val before = liveObjects()
        val tooLong = PayloadBucket.TRANSIENT.ttl + 1.minutes

        assertFailsWith<IllegalArgumentException> {
            withNatsCallTimeout(tooLong) { blobs.checksum(Blob(blob(LARGE))) }
        }
        assertEquals(0, impl.calls.get())
        assertEquals(before, liveObjects())

        val small = blob(1_000)
        assertEquals(
            Number(small.checksum()),
            withNatsCallTimeout(tooLong) { blobs.checksum(Blob(small)) },
        )
    }

    @Test
    fun `parallel large calls all succeed`() = withService {
        val before = liveObjects()

        val sums = coroutineScope {
            (1..5).map { i -> async { blobs.checksum(Blob(blob(LARGE + i))) } }.awaitAll()
        }

        assertEquals((1..5).map { Number(blob(LARGE + it).checksum()) }, sums)
        assertEquals(before, liveObjects())
    }

    @Test
    fun `bucket is created with the payload TTL`() = withService {
        blobs.checksum(Blob(blob(LARGE)))

        val status = NatsConnectionManager.connection().objectStoreManagement().getStatus(
            PayloadBucket.TRANSIENT.bucketName,
        )
        assertEquals(PayloadBucket.TRANSIENT.ttl.inWholeSeconds, status.ttl?.toSeconds())
        assertEquals(StorageType.File, status.storageType)
    }

    @Test
    fun `existing bucket with a different configuration is reused`() = runTest(timeout = 2.minutes) {
        withContext(Dispatchers.Default) {
            val ttl = Duration.ofMinutes(1)
            recreateBucket(
                ObjectStoreConfiguration.builder(PayloadBucket.TRANSIENT.bucketName).ttl(
                    ttl,
                ).build(),
            )

            try {
                TestNats.client("rpc-payload-${clientCounter++}")
                    .use { client ->
                        val impl = BlobImpl()
                        client.registerService<BlobService>(impl)
                        val data = blob(LARGE)

                        assertEquals(
                            Number(data.checksum()),
                            client.service<BlobService>().checksum(Blob(data)),
                        )
                    }

                val status = NatsConnectionManager.connection().objectStoreManagement()
                    .getStatus(PayloadBucket.TRANSIENT.bucketName)
                assertEquals(ttl, status.ttl, "existing bucket must not be replaced")
            } finally {
                recreateBucket(null)
            }
        }
    }

    private suspend fun recreateBucket(config: ObjectStoreConfiguration?) {
        val management = NatsConnectionManager.connection().objectStoreManagement()
        withContext(Dispatchers.IO) {
            if (PayloadBucket.TRANSIENT.bucketName in management.bucketNames) {
                management.delete(
                    PayloadBucket.TRANSIENT.bucketName,
                )
            }

            if (config != null) {
                management.create(config)
            }
        }
        TestNats.disable()
        TestNats.load()
    }

    private fun withService(block: suspend Fixture.() -> Unit) = runTest(timeout = 2.minutes) {
        TestNats.client("rpc-payload-${clientCounter++}").use { client ->
            val impl = BlobImpl()
            client.registerService<BlobService>(impl)
            val fixture = Fixture(client, client.service(), impl)
            withContext(Dispatchers.Default) { fixture.block() }
        }
    }

    private fun Fixture.method(name: String): MethodDescriptor {
        return client.serviceDescriptor(BlobService::class.java).methods.single {
            it.kotlinName == name
        }
    }

    private fun store(): ObjectStore {
        return NatsConnectionManager.connection().objectStore(PayloadBucket.TRANSIENT.bucketName)
    }

    private fun liveObjects(): Set<String> {
        val management = NatsConnectionManager.connection().objectStoreManagement()
        if (PayloadBucket.TRANSIENT.bucketName !in management.bucketNames) return emptySet()

        return store().list
            .filterNot { it.isDeleted }
            .mapTo(HashSet()) { it.objectName }
    }

    companion object {
        private const val LARGE = 5 * 1024 * 1024

        fun blob(size: Int) = ByteArray(size) { (it * 31 + it / 7).toByte() }

        fun ByteArray.checksum(): Long = fold(17L) { acc, b -> acc * 31 + b }
    }
}
