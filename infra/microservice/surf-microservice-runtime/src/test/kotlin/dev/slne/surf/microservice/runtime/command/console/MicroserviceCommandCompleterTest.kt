package dev.slne.surf.microservice.runtime.command.console

import dev.slne.surf.microservice.api.command.MicroserviceCommand
import dev.slne.surf.microservice.api.command.MicroserviceCommandContext
import dev.slne.surf.microservice.runtime.command.MicroserviceCommandDispatcher
import org.jline.reader.Candidate
import org.jline.reader.impl.DefaultParser
import kotlin.test.Test
import kotlin.test.assertEquals

class MicroserviceCommandCompleterTest {
    private val commands = listOf(
        command("help", "h"),
        command("health"),
        command("exit", "quit"),
    )
    private val completer = MicroserviceCommandCompleter(
        MicroserviceCommandDispatcher(
            listCommands = { commands },
            findCommand = { label -> commands.firstOrNull { command -> command.matches(label) } },
        ),
    )

    @Test
    fun `offers every label of a command on an empty line`() {
        assertEquals(listOf("exit", "h", "health", "help", "quit"), complete(""))
    }

    @Test
    fun `offers the labels that start with the typed word`() {
        assertEquals(listOf("health", "help"), complete("he"))
    }

    @Test
    fun `ignores the case of the typed word`() {
        assertEquals(listOf("health", "help"), complete("HE"))
    }

    @Test
    fun `offers nothing after the label`() {
        assertEquals(emptyList(), complete("help he"))
    }

    private fun complete(line: String): List<String> {
        val candidates = ArrayList<Candidate>()
        completer.complete(null, DefaultParser().parse(line, line.length), candidates)

        return candidates.map(Candidate::value).sorted()
    }

    private fun command(name: String, vararg aliases: String): MicroserviceCommand {
        return object : MicroserviceCommand(name, *aliases) {
            override suspend fun MicroserviceCommandContext.execute(args: List<String>) = Unit
        }
    }
}
