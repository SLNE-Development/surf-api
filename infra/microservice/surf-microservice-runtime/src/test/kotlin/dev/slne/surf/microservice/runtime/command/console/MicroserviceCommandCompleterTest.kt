package dev.slne.surf.microservice.runtime.command.console

import dev.slne.surf.api.command.argument.greedyString
import dev.slne.surf.api.command.argument.string
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.suggestsWith
import dev.slne.surf.microservice.api.command.MicroserviceCommandSource
import dev.slne.surf.microservice.api.command.command
import dev.slne.surf.microservice.runtime.command.CommandLine
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandRegistrar
import dev.slne.surf.microservice.runtime.command.RecordingCommandOutput
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import net.kyori.adventure.text.Component
import org.jline.reader.Candidate
import org.jline.reader.LineReader
import org.jline.reader.LineReaderBuilder
import org.jline.reader.Parser
import org.jline.terminal.Terminal
import org.jline.terminal.TerminalBuilder
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class MicroserviceCommandCompleterTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val commands = MicroserviceCommandRegistrar(CommandOwner("test", scope))
    private val sender = CommandLine(
        source = MicroserviceCommandSource.CONSOLE,
        scope = scope,
        output = RecordingCommandOutput(),
    )
    private val completer = MicroserviceCommandCompleter(commands, sender)

    init {
        commands.registry.register(command("help", "h") { executes { } })
        commands.registry.register(command("health") { executes { } })
        commands.registry.register(
            command("greet") {
                val name = word().suggestsWith {
                    suggest("Alice", tooltip = Component.text("the first"))
                    suggest("Bob")
                }

                argument("name", name)
                executes { }
            },
        )
        commands.registry.register(
            command("say") {
                val text = greedyString().suggestsWith {
                    suggest("big apple")
                }

                argument("text", text)
                executes { }
            },
        )
        commands.registry.register(
            command("mute") {
                val player = string().suggestsWith {
                    suggest("\"Player Name\"")
                }

                argument("player", player)
                executes { }
            },
        )
        commands.publish(builtins = emptyList())
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
    }

    @Test
    fun `offers the labels that start with the typed word, ignoring its case`() {
        assertEquals(listOf("health", "help"), values("HE"))
    }

    @Test
    fun `offers the suggestions of the argument at the cursor`() {
        assertEquals(listOf("Alice"), values("greet Al"))
        assertEquals(listOf("Alice", "Bob"), values("GREET "))
    }

    @Test
    fun `keeps what stands before a suggestion that replaces earlier words`() {
        assertEquals(listOf("apple"), values("say big ap"))
    }

    @Test
    fun `shows the tooltip of a suggestion as its description`() {
        assertEquals("the first", complete("greet Al").single().descr())
    }

    @Test
    fun `offers nothing where the command suggests nothing`() {
        assertEquals(emptyList(), values("health "))
    }

    @Test
    fun `tab in a terminal completes the argument`() {
        terminal("greet Al\t\n".byteInputStream()).use { terminal ->
            val reader = reader(terminal)

            assertEquals("greet Alice", reader.readLine().trim())
        }
    }

    @Test
    fun `tab in a terminal writes a suggestion with a space without quoting it`() {
        terminal("say \t\n".byteInputStream()).use { terminal ->
            val reader = reader(terminal)

            assertEquals("say big apple", reader.readLine().trim())
        }
    }

    @Test
    fun `tab in a terminal writes a quoted suggestion without quoting it again`() {
        terminal("mute \t\n".byteInputStream()).use { terminal ->
            val reader = reader(terminal)

            assertEquals("mute \"Player Name\"", reader.readLine().trim())
        }
    }

    @Test
    fun `a line with exclamation marks is read as it is typed`() {
        terminal("say a\nsay !!\n".byteInputStream()).use { terminal ->
            val reader = reader(terminal)
            reader.readLine()

            assertEquals("say !!", reader.readLine())
        }
    }

    private fun values(typed: String): List<String> {
        return complete(typed).map(Candidate::value).sorted()
    }

    private fun complete(typed: String): List<Candidate> {
        val candidates = ArrayList<Candidate>()

        terminal(InputStream.nullInputStream()).use { terminal ->
            val reader = reader(terminal)
            val line = reader.parser.parse(typed, typed.length, Parser.ParseContext.COMPLETE)
            completer.complete(reader, line, candidates)
        }

        return candidates
    }

    private fun terminal(input: InputStream): Terminal {
        return TerminalBuilder.builder()
            .system(false)
            .streams(input, ByteArrayOutputStream())
            .type("xterm")
            .build()
    }

    private fun reader(terminal: Terminal): LineReader {
        return consoleLineReader(LineReaderBuilder.builder().terminal(terminal), completer)
    }
}
