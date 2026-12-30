package dev.slne.surf.microservice.runtime.command.builtin

import dev.slne.surf.api.command.argument.integer
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import dev.slne.surf.microservice.api.command.command
import dev.slne.surf.microservice.runtime.command.CommandLine
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar
import dev.slne.surf.microservice.runtime.command.RecordingCommandOutput
import dev.slne.surf.microservice.runtime.health.MicroserviceHealth
import dev.slne.surf.microservice.runtime.spark.MicroserviceSpark
import kotlinx.coroutines.*
import org.springframework.boot.health.contributor.*
import kotlin.io.path.Path
import kotlin.test.*

class BuiltinCommandsTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = MicroserviceCommandRegistrar(CommandOwner("test", scope))
    private val output = RecordingCommandOutput()

    @AfterTest
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `help lists name, aliases and description of every command sorted by name`() = runBlocking {
        commands.registry.register(command("ban", "b", "block") { executes { } })
        publish()

        run("help")

        assertEquals(
            listOf(
                "Commands:",
                "  ban (b, block)",
                "  exit (quit) - Shuts down the microservice.",
                "  health - Checks the readiness of all components.",
                "  help - Lists all commands, or shows the usage of one.",
                "  spark - Runs a spark profiler command.",
            ),
            output.lines,
        )
    }

    @Test
    fun `help of a command shows its usage`() = runBlocking {
        commands.registry.register(
            command("manual") {
                description("Shows the manual.")

                literal("page") {
                    argument("number", integer())
                    executes { }
                }
                literal("index") { executes { } }
            },
        )
        publish()

        run("help manual")

        assertEquals(
            listOf("manual - Shows the manual.", "  manual page <number>", "  manual index"),
            output.lines,
        )
    }

    @Test
    fun `help of an unknown command fails`() = runBlocking {
        publish()

        assertTrue(run("help missing").isFailed)
        assertContains(output.errors.single(), "missing")
    }

    @Test
    fun `help completes the names of the commands`() = runBlocking {
        publish()

        val line = run("help")
        val suggestions = commands.suggest(line, "help he").get()

        assertEquals(listOf("health", "help"), suggestions.list.map { it.text })
    }

    @Test
    fun `exit requests a shutdown and answers`() = runBlocking {
        publish()

        assertTrue(run("quit").isShutdownRequested)
        assertEquals(listOf("Shutting down the microservice..."), output.lines)
    }

    @Test
    fun `health reports healthy checks`() = runBlocking {
        publish(health("database" to up(), "nats" to up()))

        assertFalse(run("health").isFailed)
        assertEquals(listOf("healthy (2 checks)"), output.lines)
    }

    @Test
    fun `health fails with every unhealthy check`() = runBlocking {
        val database = CompositeHealthContributor.fromMap(
            mapOf(
                "main" to HealthIndicator {
                    Health.down().withDetail("error", "connection refused").build()
                },
            ),
        )
        publish(health("nats" to up(), "database" to database))

        assertTrue(run("health").isFailed)
        assertContains(output.errors.single(), "unhealthy\n- database[main]: connection refused")
    }

    @Test
    fun `spark fails while it is not running`() = runBlocking {
        publish()

        assertTrue(run("spark health").isFailed)
        assertContains(output.errors.single(), "spark is not running.")
    }

    private fun publish(health: MicroserviceHealth = health()) {
        val spark = MicroserviceSpark(Path("unused"))

        commands.publish(builtinCommands(health, spark, commands))
    }

    private suspend fun run(line: String): CommandLine {
        return commands.run(MicroserviceCommandSource.CONSOLE, output, line)
    }

    private fun health(vararg contributors: Pair<String, HealthContributor>): MicroserviceHealth {
        return MicroserviceHealth(
            { HealthContributors.of(CompositeHealthContributor.fromMap(contributors.toMap())) },
        )
    }

    private fun up() = HealthIndicator { Health.up().build() }
}
