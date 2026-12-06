package dev.slne.surf.nats.client

import dev.slne.surf.nats.NatsClient
import dev.slne.surf.nats.PingService
import dev.slne.surf.nats.event.NatsListener
import dev.slne.surf.nats.test.proto.v1.Created
import dev.slne.surf.nats.test.proto.v1.Text
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class UnconnectedClientTest {

    class CreatedListener {

        @NatsListener
        fun on(event: Created) {
        }
    }

    private val clients = ArrayList<NatsClientImpl>()

    @AfterEach
    fun closeClients() {
        for (client in clients) {
            client.close()
        }
    }

    private fun create(name: String): NatsClientImpl {
        return (NatsClient.create(name) as NatsClientImpl).also { clients += it }
    }

    private fun createConnected(name: String): NatsClientImpl {
        return create(name).also { it.connect() }
    }

    private suspend fun assertRejectsEveryCall(client: NatsClientImpl) {
        val failures = listOf(
            assertFailsWith<IllegalStateException> { client.publish(Created(1)) },
            assertFailsWith<IllegalStateException> { client.registerListener(CreatedListener()) },
            assertFailsWith<IllegalStateException> {
                client.registerService(
                    PingService::class,
                    object : PingService {
                        override suspend fun ping(): Text = Text("pong")
                    },
                )
            },
            assertFailsWith<IllegalStateException> { client.service(PingService::class) },
            assertFailsWith<IllegalStateException> {
                client.lazyService(PingService::class).ping()
            },
        )

        for (failure in failures) {
            assertContains(failure.message.orEmpty(), "NatsClient[${client.name}]")
            assertContains(failure.message.orEmpty(), "SurfLifecycle.onLoad")
            assertContains(failure.message.orEmpty(), "@Bean")
        }
    }

    @Test
    fun `a client no context connected rejects every call while nothing is connected`() = runTest {
        assertRejectsEveryCall(create("unconnected-alone"))
    }

    @Test
    fun `an unconnected client rejects every call beside a connected one`() = runTest {
        createConnected("unconnected-bean")

        assertRejectsEveryCall(create("unconnected-rider"))
    }

    @Test
    fun `a connected client keeps working while a client no context connected closes`() {
        val connected = createConnected("unconnected-connected")
        create("unconnected-closing").close()

        connected.publish(Created(1))
    }
}
