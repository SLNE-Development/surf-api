package dev.slne.surf.api.command.argument

import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.suggestsValues
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.audience.Audience
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ChoiceArgumentsTest {

    private enum class Difficulty {
        PEACEFUL,
        VERY_HARD,
    }

    @Test
    fun `choice reads one of its words, ignoring case`() = runTest {
        val type = choice("--system", "--warn")

        assertEquals("--system", type.read("--system"))
        assertEquals("--warn", type.read("--WARN"))
        assertEquals("argument.enum.invalid(--war)", type.failureFor("--war"))
        assertEquals("argument.enum.invalid(--warns)", type.failureFor("--warns"))
    }

    @Test
    fun `choice with a map reads the value of the word`() = runTest {
        val type = choice(mapOf("on" to true, "off" to false))

        assertEquals(true, type.read("On"))
        assertEquals(false, type.read("off"))
        assertEquals("argument.enum.invalid(maybe)", type.failureFor("maybe"))
    }

    @Test
    fun `enum reads the lowercase name of an entry, ignoring case`() = runTest {
        val type = enum<Difficulty>()

        assertEquals(Difficulty.VERY_HARD, type.read("very_hard"))
        assertEquals(Difficulty.PEACEFUL, type.read("Peaceful"))
        assertEquals("argument.enum.invalid(hard)", type.failureFor("hard"))
    }

    @Test
    fun `enum reads what its formatter writes`() = runTest {
        val type = enum<Difficulty> { it.name.lowercase().replace('_', '-') }

        assertEquals(Difficulty.VERY_HARD, type.read("very-hard"))
        assertEquals("argument.enum.invalid(very_hard)", type.failureFor("very_hard"))
    }

    @Test
    fun `enum and choice suggest through their formatter`() = runTest {
        val difficulty = enum<Difficulty> { it.name.lowercase().replace('_', '-') }
        val switch = choice(mapOf("on" to true, "off" to false))

        assertEquals(listOf("peaceful", "very-hard"), difficulty.suggestionsFor(""))
        assertEquals(listOf("very-hard"), difficulty.suggestionsFor("VE"))
        assertEquals(
            listOf("very-hard"),
            difficulty.suggestsValues { listOf(Difficulty.VERY_HARD) }.suggestionsFor(""),
        )
        assertEquals(listOf("on", "off"), switch.suggestionsFor(""))
        assertEquals(listOf("off"), switch.suggestsValues { listOf(false) }.suggestionsFor(""))
    }

    @Test
    fun `choice rejects a value that is not a word when the command is defined`() {
        val failure = assertFailsWith<CommandDefinitionException> {
            command<Audience>("player") {
                val target = argument("target", choice("#list", "all"))
                executes { target() }
            }.definition
        }

        assertEquals(
            "Command '/player <target>': '#list' is not a word; declare it with literal",
            failure.message,
        )
    }

    @Test
    fun `an enum whose formatter writes a phrase is rejected when the command is defined`() {
        val failure = assertFailsWith<CommandDefinitionException> {
            command<Audience>("world") {
                argument("difficulty", enum<Difficulty> { it.name.replace('_', ' ') }) { value ->
                    executes { value() }
                }
            }.definition
        }

        assertEquals(
            "Command '/world <difficulty>': 'VERY HARD' is not a word; declare it with literal",
            failure.message,
        )
    }

    @Test
    fun `values that the command line cannot tell apart are a mistake of the caller`() {
        assertFailsWith<IllegalArgumentException> { choice() }
        assertFailsWith<IllegalArgumentException> { choice("on", "ON") }
        assertFailsWith<IllegalArgumentException> { enum<Difficulty> { "same" } }
    }
}
