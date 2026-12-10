package dev.slne.surf.nats

import dev.slne.surf.nats.client.NatsClientImpl
import dev.slne.surf.nats.connection.NatsConnectionManager
import dev.slne.surf.nats.connection.SharedNatsConnection
import dev.slne.surf.nats.embedded.EmbeddedNats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText

/**
 * Connects the shared NATS connection of this JVM to the test server.
 *
 * Installs a test `config.yml`, which also sets the handler limits of the limited test services.
 */
object TestNats {

    /**
     * The `max-offloaded-payload-bytes` of the test `config.yml`.
     */
    const val OFFLOADED_PAYLOAD_LIMIT = 8 * 1024 * 1024

    private val configDirectory: Path by lazy { createConfigDirectory() }

    private fun createConfigDirectory(): Path {
        val directory = Files.createTempDirectory("surf-nats-test")
        val config = """
            |servers:
            |  - "${TestNatsServer.url}"
            |max-concurrent-handlers-by-service:
            |  "${LimitedService.NATS_DESCRIPTOR.protoName}": 1
            |  "${LimitedPersistentService.NATS_DESCRIPTOR.protoName}": 1
            |  "${LaneService.NATS_DESCRIPTOR.protoName}": 2
            |max-concurrent-long-handlers-by-service:
            |  "${LaneService.NATS_DESCRIPTOR.protoName}": 1
            |max-offloaded-payload-bytes: $OFFLOADED_PAYLOAD_LIMIT
            |""".trimMargin()
        directory.resolve("config.yml").writeText(config)

        return directory
    }

    /**
     * Installs the test `config.yml` as the NATS configuration directory. Does nothing when already
     * installed.
     */
    fun installConfiguration() {
        EmbeddedNats.useConfigDirectory(configDirectory)
    }

    private val holderLock = Any()
    private var hasShare = false

    /**
     * Connects to the test server and holds a share of the connection until [disable], so closing
     * the connected clients of a test never closes the connection. Does nothing when already
     * connected.
     */
    suspend fun load() {
        installConfiguration()
        withContext(Dispatchers.IO) {
            synchronized(holderLock) {
                if (hasShare) {
                    NatsConnectionManager.connect()
                } else {
                    SharedNatsConnection.acquire()
                    hasShare = true
                }
            }
        }
    }

    /**
     * Releases the share of [load], which drains and closes the connection once no client holds it.
     */
    suspend fun disable() {
        withContext(Dispatchers.IO) {
            synchronized(holderLock) {
                if (hasShare) {
                    hasShare = false
                    SharedNatsConnection.release()
                } else {
                    NatsConnectionManager.disconnect()
                }
            }
        }
    }

    /**
     * Creates a client named [name] and connects it, as the context of a bean client does.
     */
    internal fun client(name: String): NatsClientImpl {
        val client = NatsClient.create(name) as NatsClientImpl

        try {
            client.connect()
        } catch (e: Throwable) {
            client.close()
            throw e
        }

        return client
    }
}
