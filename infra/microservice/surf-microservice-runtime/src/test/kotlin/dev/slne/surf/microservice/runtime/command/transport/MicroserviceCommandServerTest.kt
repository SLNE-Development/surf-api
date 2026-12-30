package dev.slne.surf.microservice.runtime.command.transport

import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.argument.string
import dev.slne.surf.api.command.fail
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.microservice.api.command.MicroserviceCommandContext
import dev.slne.surf.microservice.api.command.command
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar
import dev.slne.surf.microservice.runtime.command.transport.CommandSocketClient.Response
import kotlinx.coroutines.*
import net.kyori.adventure.text.Component
import org.junit.jupiter.api.AfterEach
import java.io.DataOutputStream
import java.nio.channels.Channels
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Speaks the wire format of `microservicectl`
 * (`tooling/gradle-plugin/src/main/resources/microservicectl`).
 */
class MicroserviceCommandServerTest {
    private val socketDirectory: Path = Files.createTempDirectory("sms")
    private val socketPath: Path = socketDirectory.resolve("c.sock")
    private val uncaught = CopyOnWriteArrayList<Throwable>()
    private val scope = CoroutineScope(
        SupervisorJob() +
            Dispatchers.Default +
            CoroutineExceptionHandler { _, exception -> uncaught += exception },
    )
    private val shutdownRequest = CompletableDeferred<Unit>()
    private val floodLinesSent = AtomicInteger()
    private val floodFinished = AtomicBoolean()
    private val lingerStarted = CompletableDeferred<Unit>()
    private val lingerCleanedUp = AtomicBoolean()
    private val stuckStarted = CompletableDeferred<Unit>()
    private val stuckRelease = CompletableDeferred<Unit>()

    private val commands = MicroserviceCommandRegistrar(CommandOwner("test", scope))
    private val server = MicroserviceCommandServer(
        commands = commands,
        requestShutdown = { shutdownRequest.complete(Unit) },
        socketPath = socketPath,
        stopTimeout = STOP_TIMEOUT,
    )
    private val client = CommandSocketClient(socketPath)

    init {
        commands.registry.register(
            command("echo") {
                val first = argument("first", string())
                val second = argument("second", greedyString())

                executes {
                    sender.sendMessage(Component.text(first()))
                    sender.sendMessage(Component.text(second()))
                }
            },
        )
        register("fails") {
            sender.sendMessage(Component.text("detail"))
            fail(Component.text("failed"))
        }
        register("exit") {
            sender.sendMessage(Component.text("bye"))
            sender.requestShutdown()
        }
        register("crash") { throw InternalError("crashed") }
        register("linger") {
            lingerStarted.complete(Unit)

            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    delay(100)
                    lingerCleanedUp.set(true)
                }
            }
        }
        register("stuck") {
            stuckStarted.complete(Unit)
            withContext(NonCancellable) { stuckRelease.await() }
        }
        register("flood") {
            try {
                repeat(FLOOD_LINE_COUNT) {
                    sender.sendMessage(Component.text(FLOOD_LINE))
                    floodLinesSent.incrementAndGet()
                }
            } finally {
                floodFinished.set(true)
            }
        }
        commands.publish(builtins = emptyList())
    }

    @AfterEach
    fun tearDown() {
        stuckRelease.complete(Unit)
        runBlocking { server.stop() }
        scope.cancel()
        socketDirectory.deleteIfExists()
    }

    @Test
    fun `streams the output and exits with 0`() = runBlocking {
        server.start(scope)

        val response = send("echo", "a b", "ü")

        assertEquals(Response(lines = listOf("OUT a b", "OUT ü"), exitCode = 0), response)
    }

    @Test
    fun `reports a failed command on standard error and exits with 1`() = runBlocking {
        server.start(scope)

        val response = send("fails")

        assertEquals(1, response.exitCode)
        assertEquals("OUT detail", response.lines.first())
        assertEquals("ERR failed", response.lines.last().replace(ANSI_SEQUENCE, ""))
    }

    @Test
    fun `reports an unknown command and exits with 1`() = runBlocking {
        server.start(scope)

        assertEquals(1, send("missing").exitCode)
    }

    @Test
    fun `rejects a request with a wrong header and exits with 2`() = runBlocking {
        server.start(scope)

        val response = exchange { output -> output.writeInt(0x12345678) }

        assertEquals(2, response.exitCode)
    }

    @Test
    fun `requests the shutdown after the response`() = runBlocking {
        server.start(scope)

        val response = send("exit")

        assertEquals(Response(listOf("OUT bye"), exitCode = 0), response)
        withTimeout(5.seconds) { shutdownRequest.await() }
    }

    @Test
    fun `answers a command that throws an error and keeps serving`() = runBlocking {
        server.start(scope)

        assertEquals(1, send("crash").exitCode)

        assertEquals(0, send("echo", "still", "there").exitCode)
        assertEquals(emptyList(), uncaught)
    }

    @Test
    fun `stops without waiting for a client that sends nothing`() = runBlocking {
        server.start(scope)

        client.connect().use {
            delay(200)

            withTimeout(5.seconds) { server.stop() }
        }
    }

    @Test
    fun `stops without waiting for a client that does not read a large response`() = runBlocking {
        server.start(scope)

        client.connect().use { channel ->
            val request = DataOutputStream(Channels.newOutputStream(channel))
            client.writeRequest(request, listOf("flood"))
            awaitStalledFlood()

            withTimeout(5.seconds) { server.stop() }

            // Without closing the connection, stop() only returns after STOP_TIMEOUT with the write
            // still blocked.
            assertTrue(
                floodFinished.get(),
                "stop returned while the response write was still blocked",
            )
        }
    }

    @Test
    fun `waits for a cancelled command to finish on stop`() = runBlocking {
        server.start(scope)

        client.connect().use { channel ->
            val request = DataOutputStream(Channels.newOutputStream(channel))
            client.writeRequest(request, listOf("linger"))
            withTimeout(EXCHANGE_TIMEOUT) { lingerStarted.await() }

            server.stop()

            assertTrue(lingerCleanedUp.get(), "stop returned before the command finished")
        }
    }

    @Test
    fun `stops after the timeout when a command ignores the cancellation`() = runBlocking {
        server.start(scope)

        client.connect().use { channel ->
            val request = DataOutputStream(Channels.newOutputStream(channel))
            client.writeRequest(request, listOf("stuck"))
            withTimeout(EXCHANGE_TIMEOUT) { stuckStarted.await() }

            withTimeout(5.seconds) { server.stop() }
        }
    }

    @Test
    fun `deletes the socket file on stop`() = runBlocking {
        server.start(scope)
        server.stop()

        assertFalse(socketPath.exists())
    }

    private suspend fun send(vararg command: String): Response {
        return exchange { output -> client.writeRequest(output, command.asList()) }
    }

    private fun register(name: String, block: suspend MicroserviceCommandContext.() -> Unit) {
        commands.registry.register(command(name) { executes { block() } })
    }

    /**
     * Waits until the flood command blocks on a full socket buffer.
     */
    private suspend fun awaitStalledFlood() = withTimeout(EXCHANGE_TIMEOUT) {
        var previous = -1

        while (true) {
            val current = floodLinesSent.get()
            if (current == previous && current > 0) break

            previous = current
            delay(300)
        }

        check(floodLinesSent.get() < FLOOD_LINE_COUNT) {
            "The flood command finished without blocking."
        }
    }

    private suspend fun exchange(writeRequest: (DataOutputStream) -> Unit): Response {
        return withTimeout(EXCHANGE_TIMEOUT) {
            runInterruptible(Dispatchers.IO) { client.exchange(writeRequest) }
        }
    }

    private companion object {
        const val FLOOD_LINE_COUNT = 10_000
        val FLOOD_LINE = "x".repeat(64 * 1024)
        val ANSI_SEQUENCE = Regex("\u001B\\[[0-9;]*m")
        val EXCHANGE_TIMEOUT = 10.seconds
        val STOP_TIMEOUT = 1.seconds
    }
}
