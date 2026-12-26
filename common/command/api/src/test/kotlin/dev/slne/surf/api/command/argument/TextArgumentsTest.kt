package dev.slne.surf.api.command.argument

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.suggestsValues
import dev.slne.surf.api.messages.adventure.plain
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.minimessage.MiniMessage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class TextArgumentsTest {

    @Test
    fun `word reads one unquoted word`() = runTest {
        assertEquals("a-b_c.d+1", word().read("a-b_c.d+1"))
        assertFailsWith<IllegalStateException> { word().read("two words") }
        assertFailsWith<IllegalStateException> { word().read("\"quoted\"") }
    }

    @Test
    fun `string reads a word or a quoted phrase`() = runTest {
        assertEquals("word", string().read("word"))
        assertEquals("two words", string().read("\"two words\""))
        assertEquals("", string().read("\"\""))
        assertFailsWith<CommandSyntaxException> { string().read("\"open") }
    }

    @Test
    fun `greedyString reads the rest of the line`() = runTest {
        val type = greedyString()

        assertTrue(type.syntax.isGreedy)
        assertEquals("anything \"at\" all, #really", type.read("anything \"at\" all, #really"))
        assertEquals("", type.read(""))
    }

    @Test
    fun `suggested texts are quoted where string needs it`() = runTest {
        assertEquals(listOf("word"), word().suggestsValues { listOf("word") }.suggestionsFor(""))
        assertEquals(
            listOf("\"two words\""),
            string().suggestsValues { listOf("two words") }.suggestionsFor(""),
        )
        assertEquals(
            listOf("two words"),
            greedyString().suggestsValues { listOf("two words") }.suggestionsFor(""),
        )
    }

    @Test
    fun `miniMessage turns the text into a component`() = runTest {
        val plain = miniMessage().read("\"<red>Hello you\"")
        val greedy = miniMessage(greedy = true).read("<red>Hello you")

        assertEquals(Component.text("Hello you", NamedTextColor.RED), plain)
        assertEquals(plain, greedy)
        assertEquals(Component.empty(), miniMessage(greedy = true).read(""))
    }

    @Test
    fun `miniMessage repeats the input that its parser rejects`() = runTest {
        val strict = MiniMessage.builder()
            .strict(true)
            .build()
        val type = miniMessage(greedy = true, parser = strict)

        val failure = type.failureComponentFor("<red>unclosed")

        assertEquals("argument.component.invalid(<red>unclosed)", translationIn(failure))
        assertEquals(2, failure.plain().lines().size)
    }

    @Test
    fun `suggested components are written with the parser of the argument`() = runTest {
        val value = Component.text("Hello", NamedTextColor.RED)

        val suggestions = miniMessage(greedy = true)
            .suggestsValues { listOf(value) }
            .suggestionsFor("")

        assertEquals(listOf("<red>Hello"), suggestions)
    }
}
