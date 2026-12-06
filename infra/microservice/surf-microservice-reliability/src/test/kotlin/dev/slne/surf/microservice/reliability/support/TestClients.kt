package dev.slne.surf.microservice.reliability.support

import dev.slne.surf.nats.InternalNatsApi
import dev.slne.surf.nats.NatsClient
import dev.slne.surf.nats.embedded.EmbeddedNats
import java.util.*

/**
 * Creates NATS clients with unique names, so tests never collide with clients a previous test left
 * open.
 */
object TestClients {

    /**
     * A unique client name starting with [prefix].
     */
    fun uniqueName(prefix: String): String = "$prefix-${UUID.randomUUID().toString().take(8)}"

    /**
     * Creates a client named after [prefix] and connects it, as the context of a bean client does.
     */
    @OptIn(InternalNatsApi::class)
    fun create(prefix: String): NatsClient {
        val client = NatsClient.create(uniqueName(prefix))

        try {
            EmbeddedNats.control(client).connect()
        } catch (e: Throwable) {
            client.close()
            throw e
        }

        return client
    }
}
