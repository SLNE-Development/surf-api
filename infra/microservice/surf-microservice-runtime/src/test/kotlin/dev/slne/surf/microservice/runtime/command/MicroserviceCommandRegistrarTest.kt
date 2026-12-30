package dev.slne.surf.microservice.runtime.command

import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.argument.*
import dev.slne.surf.api.command.fail
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.nativeArgument
import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandContext
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import dev.slne.surf.microservice.api.command.command
import kotlinx.coroutines.*
import net.kyori.adventure.text.Component
import kotlin.test.*

class MicroserviceCommandRegistrarTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = MicroserviceCommandRegistrar(CommandOwner("test", scope))
    private val output = RecordingCommandOutput()

    @AfterTest
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `arguments of microservicectl reach the command unchanged`() = runBlocking {
        publish(
            command("echo") {
                val first = argument("first", string())
                val rest = argument("rest", greedyString())

                executes { sender.sendMessage(Component.text("[${first()}][${rest()}]")) }
            },
        )
        val firsts = listOf("plain", "with space", "a \"b\" 'c' \\d", "\"quoted\"", "foo:bar", "")

        for (first in firsts) {
            output.lines.clear()

            send("echo", first, "  x  \"y\"", "z")

            assertEquals(listOf("[$first][  x  \"y\" z]"), output.lines, output.errors.toString())
        }
    }

    @Test
    fun `an argument with a space for a single word fails instead of being split`() = runBlocking {
        publish(
            command("two") {
                val first = argument("first", word())
                val second = argument("second", word())

                executes { sender.sendMessage(Component.text("${first()}+${second()}")) }
            },
        )

        val line = send("two", "a b")

        assertTrue(line.isFailed)
        assertEquals(emptyList(), output.lines)
    }

    @Test
    fun `an argument is never read as another branch of the command`() = runBlocking {
        publish(
            command("count") {
                literal("remove") { literal("all") { executes { record("removed all") } } }
                argument("times", integer()) { times ->
                    argument("text", string()) { text ->
                        executes { record("${times()} times ${text()}") }
                    }
                }
                argument("flag", boolean()) { flag ->
                    argument("rest", greedyString()) { rest ->
                        executes { record("${flag()} ${rest()}") }
                    }
                }
                argument("text", greedyString()) { text ->
                    executes { record("text ${text()}") }
                }
            },
        )

        assertTrue(send("count", "remove all").isFailed)
        assertTrue(send("count", "42 hello").isFailed)
        assertEquals(emptyList(), output.lines)

        send("count", "42", "\"hello\"")
        send("count", "42", "hello world")
        send("count", "true", "a b", "c")
        send("count", "just", "words here")

        val expected = listOf(
            "42 times \"hello\"",
            "42 times hello world",
            "true a b c",
            "text just words here",
        )
        assertEquals(expected, output.lines)
    }

    @Test
    fun `a native greedy argument takes the remaining arguments as they are`() = runBlocking {
        publish(
            command("tail") {
                val text = nativeArgument("test:tail", isGreedy = true, type = ::restOfLine)
                val tail = argument("tail", text)

                executes { record("[${tail()}]") }
            },
        )

        send("tail", "a b")
        send("tail", "\"a\"", "", "b c")

        assertEquals(listOf("[a b]", "[\"a\"  b c]"), output.lines, output.errors.toString())
    }

    @Test
    fun `a greedy native argument never loses the quotes of its text`() = runBlocking {
        publish(
            command("say") {
                val type = nativeArgument("test:say", isGreedy = true) {
                    StringArgumentType.string()
                }
                val text = argument("text", type)

                executes { record(text()) }
            },
        )

        send("say", "plain")

        assertTrue(send("say", "\"a b\"").isFailed)
        assertEquals(listOf("plain"), output.lines)
    }

    @Test
    fun `a native argument that reads up to a space gets no quotes`() = runBlocking {
        publish(
            command("pair") {
                val first = argument("first", nativeArgument("test:first", type = ::untilSpace))
                val second = argument("second", nativeArgument("test:second", type = ::untilSpace))

                executes { record("[${first()}][${second()}]") }
            },
        )

        send("pair", "", "\"open")
        send("pair", "a\"b", "'")

        assertTrue(send("pair", "a", "").isFailed)
        assertTrue(send("pair", "a b", "c").isFailed)
        assertEquals(listOf("[][\"open]", "[a\"b][']"), output.lines)
    }

    @Test
    fun `a native argument reads a text with spaces as it is`() = runBlocking {
        publish(
            command("data") {
                val data = argument("data", nativeArgument("test:data", type = ::braces))

                executes { record(data()) }
            },
        )

        send("data", "{\"a\": \"b c\"}")

        assertEquals(listOf("{\"a\": \"b c\"}"), output.lines, output.errors.toString())
    }

    @Test
    fun `a native argument that unquotes never loses the quotes of an argument`() = runBlocking {
        publish(
            command("name") {
                val name = argument("name", nativeArgument("test:name", type = ::quotable))

                executes { record(name()) }
            },
        )

        send("name", "plain")

        assertTrue(send("name", "\"quoted\"").isFailed)
        assertTrue(send("name", "a b").isFailed)
        assertEquals(listOf("plain"), output.lines)
    }

    @Test
    fun `a literal and the value of a sibling are told apart`() = runBlocking {
        publish(
            command("note") {
                literal("#list") { executes { sender.sendMessage(Component.text("list")) } }
                argument("text", string()) { text ->
                    executes { sender.sendMessage(Component.text("text ${text()}")) }
                }
            },
        )

        send("note", "#list")
        send("note", "#other thing")

        assertEquals(listOf("list", "text #other thing"), output.lines)
    }

    @Test
    fun `a literal wins over a sibling argument that is declared first`() = runBlocking {
        publish(
            command("grant") {
                argument("player", string()) { player ->
                    executes { record("player ${player()}") }
                    argument("amount", word()) { amount ->
                        executes { record("${player()} ${amount()}") }
                    }
                }
                literal("*") {
                    executes { record("everyone") }
                    argument("amount", integer()) { amount ->
                        executes { record("everyone ${amount()}") }
                    }
                }
            },
        )

        run("grant *")
        send("grant", "*")
        run("grant * 1")
        send("grant", "*", "1")

        assertTrue(run("grant * many").isFailed)
        assertTrue(send("grant", "*", "many").isFailed)
        assertEquals(listOf("everyone", "everyone", "everyone 1", "everyone 1"), output.lines)
    }

    @Test
    fun `a label runs in any case and the command reads it as it is published`() = runBlocking {
        publish(command("input") { executes { sender.sendMessage(Component.text(input)) } })

        run("INPUT")
        send("Input")

        assertEquals(listOf("input", "input"), output.lines)
    }

    @Test
    fun `an unknown command fails with a hint to help`() = runBlocking {
        publish()

        val line = send("help me")

        assertTrue(line.isFailed)
        assertContains(output.errors.single(), "Unknown command 'help me'")
        assertContains(output.errors.single(), "'help'")
    }

    @Test
    fun `a syntax failure shows where the line is wrong`() = runBlocking {
        publish(command("number") { argument("value", integer()); executes { } })

        val line = run("number abc")

        assertTrue(line.isFailed)
        assertContains(output.errors.single(), "number <--[HERE]")
    }

    @Test
    fun `a command that throws answers with a generic failure`() = runBlocking {
        publish(command("broken") { executes { error("boom") } })

        val line = run("broken")

        assertTrue(line.isFailed)
        assertContains(output.errors.single(), "An unexpected error occurred")
    }

    @Test
    fun `a line waits for its command and reports a failure after a suspension`() = runBlocking {
        publish(
            command("late") {
                executes {
                    delay(100)
                    fail(Component.text("too late"))
                }
            },
        )

        val line = run("late")

        assertTrue(line.isFailed)
        assertEquals(listOf("too late"), output.errors)
    }

    @Test
    fun `a cancelled caller cancels its command and waits for it`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        var isCleanedUp = false
        publish(
            command("waits") {
                executes {
                    started.complete(Unit)

                    try {
                        awaitCancellation()
                    } finally {
                        isCleanedUp = true
                    }
                }
            },
        )
        val job = launch(Dispatchers.Default) { run("waits") }
        started.await()

        job.cancelAndJoin()

        assertTrue(isCleanedUp)
        assertEquals(emptyList(), output.errors)
    }

    @Test
    fun `a line tells its source and keeps a shutdown request`() = runBlocking {
        publish(
            command("stop") {
                executes {
                    sender.sendMessage(Component.text(sender.source.name))
                    sender.requestShutdown()
                }
            },
            command("stay") { executes { } },
        )

        assertTrue(send("stop").isShutdownRequested)
        assertFalse(run("stay").isShutdownRequested)
        assertEquals(listOf("LOCAL_SOCKET"), output.lines)
    }

    @Test
    fun `two commands of one label are rejected with a message that names both`() {
        commands.registry.register(command("ban", "b") { executes { } })

        val failure = assertFailsWith<CommandDefinitionException> {
            commands.registry.register(command("broadcast", "B") { executes { } })
        }

        assertContains(failure.message.orEmpty(), "/ban")
        assertContains(failure.message.orEmpty(), "/broadcast")
    }

    @Test
    fun `an application command replaces a built-in of any of its labels`() = runBlocking {
        commands.registry.register(command("quit") { executes { sender.requestShutdown() } })

        commands.publish(listOf(command("exit", "quit") { executes { } }))

        assertTrue(run("quit").isShutdownRequested)
        assertTrue(run("exit").isFailed)
    }

    private fun restOfLine(): ArgumentType<String> {
        return ArgumentType { reader ->
            reader.remaining.also { reader.cursor = reader.totalLength }
        }
    }

    private fun untilSpace(): ArgumentType<String> {
        return ArgumentType { reader ->
            val start = reader.cursor

            while (reader.canRead() && reader.peek() != ' ') {
                reader.skip()
            }

            reader.string.substring(start, reader.cursor)
        }
    }

    private fun braces(): ArgumentType<String> {
        return ArgumentType { reader ->
            val start = reader.cursor
            reader.expect('{')

            while (reader.canRead() && reader.peek() != '}') {
                reader.skip()
            }

            reader.expect('}')

            reader.string.substring(start, reader.cursor)
        }
    }

    private fun quotable(): ArgumentType<String> {
        return ArgumentType { reader -> reader.readString() }
    }

    private fun MicroserviceCommandContext.record(text: String) {
        sender.sendMessage(Component.text(text))
    }

    private fun publish(vararg published: MicroserviceCommand) {
        for (command in published) {
            commands.registry.register(command)
        }
        commands.publish(builtins = emptyList())
    }

    private suspend fun run(line: String): CommandLine {
        return commands.run(MicroserviceCommandSource.CONSOLE, output, line)
    }

    private suspend fun send(vararg arguments: String): CommandLine {
        return commands.run(
            source = MicroserviceCommandSource.LOCAL_SOCKET,
            output = output,
            label = arguments.first(),
            arguments = arguments.drop(1),
        )
    }
}
