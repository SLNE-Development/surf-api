package dev.slne.surf.microservice.runtime

import dev.slne.surf.microservice.runtime.command.transport.CommandSocketClient
import dev.slne.surf.microservice.runtime.command.transport.CommandSocketClient.Response
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Starts the service of `dev.slne.probe.commands` in a JVM of its own and drives it as an operator
 * does, through the console and the command socket.
 */
class MicroserviceCommandServiceTest {
    private val probe = Class.forName("dev.slne.probe.commands.CommandProbeApplicationKt")

    @Test
    fun `a started service registers its commands, runs them and reports their failures`() {
        startService().use { service ->
            val client = service.client

            assertEquals(
                Response(listOf("OUT greet [hello] Alice"), 0),
                client.send("greet", "Alice"),
            )
            assertEquals(
                Response(listOf("OUT quote [a \"b\" c] [d  'e']"), 0),
                client.send("QUOTE", "a \"b\" c", "d  'e'"),
            )

            val refused = client.send("greet", "nobody")
            assertEquals(1, refused.exitCode)
            assertContains(plain(refused), "ERR ")
            assertContains(plain(refused), "There is no player named nobody.")
            assertContains(refused.lines.single(), ESCAPE)

            val invalid = client.send("mood", "sad")
            assertEquals(1, invalid.exitCode)
            assertContains(plain(invalid), "Invalid value \"sad\"")

            val help = client.send("help")
            assertEquals(0, help.exitCode)
            assertContains(plain(help), "greet - Greets a player.")
            assertContains(plain(help), "exit (quit) - Shuts down the microservice.")
            assertEquals(0, client.send("health").exitCode)
            val spark = client.send("spark", "health")
            assertEquals(0, spark.exitCode)
            assertContains(plain(spark), "Generating server health report")

            service.type("help\n")
            service.awaitLine("greet - Greets a player.")
            service.type("health\n")
            service.awaitLine("healthy")
            service.type("greet Bob\n")
            service.awaitLine("greet [hello] Bob")
            service.type("greet nobody\n")
            service.awaitLine("There is no player named nobody.")

            assertEquals(0, client.send("exit").exitCode)
            assertEquals(0, service.awaitExit())
        }
    }

    @Test
    fun `an application command replaces a built-in`() {
        startService("--probe.replace-help=true").use { service ->
            assertEquals(
                Response(listOf("OUT the help of the service"), 0),
                service.client.send("help"),
            )
        }
    }

    @Test
    fun `two commands of one label fail the start with a message that names both`() {
        val result = ProbeJvm.run(probe, listOf("--probe.duplicate=true"))
        val output = result.output + result.errorOutput

        assertEquals(1, result.exitCode, output)
        assertContains(output, "/greet (bean sharedGreetCommand)")
        assertContains(output, "/greet (bean duplicateGreetCommand)")
    }

    private fun startService(vararg args: String): RunningService {
        val directory = Files.createTempDirectory("sms")
        val socket = directory.resolve("c.sock")
        val process = ProbeJvm.start(
            mainClass = probe,
            args = args.asList(),
            directory = directory,
            environment = mapOf("SURF_MICROSERVICE_COMMAND_SOCKET" to socket.toString()),
        )
        val service = RunningService(process, directory, CommandSocketClient(socket))
        service.awaitLine("Microservice command socket listening")

        return service
    }

    private fun plain(response: Response): String {
        return response.lines.joinToString("\n").replace(ANSI_SEQUENCE, "")
    }

    private class RunningService(
        private val process: Process,
        private val directory: Path,
        val client: CommandSocketClient,
    ) : AutoCloseable {
        private val lines = LinkedBlockingQueue<String>()
        private val output = ArrayList<String>()

        init {
            thread(isDaemon = true, name = "probe-output") {
                process.inputReader().forEachLine(lines::put)
            }
        }

        fun type(text: String) {
            process.outputStream.write(text.toByteArray())
            process.outputStream.flush()
        }

        fun awaitLine(text: String) {
            val deadline = TimeSource.Monotonic.markNow() + TIMEOUT

            while (deadline.hasNotPassedNow()) {
                val line = lines.poll(POLL_MILLIS, TimeUnit.MILLISECONDS) ?: continue
                output += line
                if (text in line) return
            }

            throw AssertionError("No output line with '$text':\n${output.joinToString("\n")}")
        }

        fun awaitExit(): Int {
            assertTrue(process.waitFor(TIMEOUT.inWholeSeconds, TimeUnit.SECONDS))

            return process.exitValue()
        }

        override fun close() {
            process.destroyForcibly().waitFor()
            directory.toFile().deleteRecursively()
        }
    }

    private companion object {
        const val ESCAPE = "\u001B["
        const val POLL_MILLIS = 100L
        val ANSI_SEQUENCE = Regex("\u001B\\[[0-9;]*m")
        val TIMEOUT = 60.seconds
    }
}
