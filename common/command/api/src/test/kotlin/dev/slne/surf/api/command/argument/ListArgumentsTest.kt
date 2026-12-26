package dev.slne.surf.api.command.argument

import com.mojang.brigadier.arguments.StringArgumentType
import dev.slne.surf.api.command.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.audience.Audience
import kotlin.test.*

class ListArgumentsTest {

    @Test
    fun `list reads the elements between its commas`() = runTest {
        val type = list(integer())

        assertTrue(type.syntax.isGreedy)
        assertEquals("brigadier:string", type.syntax.key)
        assertEquals(listOf(1), type.read("1"))
        assertEquals(listOf(1, 2, 3), type.read("1,2 , 3"))
        assertEquals(listOf("a b", "c,d"), list(string()).read("\"a b\",\"c,d\""))
    }

    @Test
    fun `list repeats the element that it cannot read`() = runTest {
        val type = list(integer(min = 1))

        assertEquals("argument.enum.invalid(two)", type.failureFor("1,two,3"))
        assertEquals("argument.enum.invalid(0)", type.failureFor("1, 0"))
        assertEquals("argument.enum.invalid(2 3)", type.failureFor("1,2 3"))
        assertEquals("argument.enum.invalid(#)", list(word()).failureFor("a,#"))
    }

    @Test
    fun `list repeats a quoted element with its commas`() = runTest {
        val type = list(string())

        assertEquals("argument.enum.invalid(\"a,b)", type.failureFor("\"a,b"))
        assertEquals("argument.enum.invalid(\"a,b\" c)", type.failureFor("x, \"a,b\" c,d"))
    }

    @Test
    fun `list has no empty element`() = runTest {
        val type = list(word())

        assertEquals("argument.enum.invalid(a,)", type.failureFor("a,"))
        assertEquals("argument.enum.invalid(a,,b)", type.failureFor("a,,b"))
        assertEquals("argument.enum.invalid(,a)", type.failureFor(",a"))
        assertEquals("argument.enum.invalid()", type.failureFor(""))
    }

    @Test
    fun `an element converts and rejects its own part of the line`() = runTest {
        val even = integer()
            .filter { it % 2 == 0 }
            .parse { number ->
                delay(1)
                "$argumentInput=$number"
            }

        val type = list(even)

        assertTrue(type.isSuspending)
        assertFalse(list(integer()).isSuspending)
        assertEquals(listOf("2=2", "4=4"), type.read("2, 4"))
        assertEquals("argument.enum.invalid(3)", type.failureFor("2,3"))
    }

    @Test
    fun `list keeps the permissions and the need for the executor of its element`() {
        val element = nativeArgument(
            "test:entity",
            needsExecutor = true,
            type = { StringArgumentType.word() },
        ).requiresPermission("test.use")

        val type = list(element)

        assertEquals(listOf("test.use"), type.permissions)
        assertTrue(type.syntax.needsExecutor)
    }

    @Test
    fun `list suggests for the element that is being typed`() = runTest {
        val type = list(choice("red", "green"))

        assertEquals(listOf("red", "green"), type.suggestionsFor(""))
        assertEquals(listOf("red,green"), type.suggestionsFor("red,g"))
        assertEquals(listOf("red, red", "red, green"), type.suggestionsFor("red, "))
    }

    @Test
    fun `list suggests past a comma inside quotes`() = runTest {
        val type = list(string().suggestsValues { listOf("Hello, World", "red") })

        assertEquals(listOf("\"Hello, World\""), type.suggestionsFor("\"Hello, W"))
        assertEquals(listOf("\"c,d\",red"), type.suggestionsFor("\"c,d\",r"))
    }

    @Test
    fun `list hands a quoted element to its providers with its commas`() = runTest {
        val inputs = ArrayList<String>()
        val type = list(string().suggestsWith { inputs += input })

        type.suggestionsFor("'a,b")
        type.suggestionsFor("x, \"a \\\",b")

        assertEquals(listOf("'a,b", "\"a \\\",b"), inputs)
    }

    @Test
    fun `suggested lists are written with the formatter of the element`() = runTest {
        val type = list(integer()).suggestsValues { listOf(listOf(1, 2)) }

        assertEquals(listOf("1,2"), type.suggestionsFor(""))
    }

    @Test
    fun `a list of greedy elements is a mistake of the caller`() {
        assertFailsWith<IllegalArgumentException> { list(greedyString()) }
        assertFailsWith<IllegalArgumentException> { list(list(word())) }
    }

    @Test
    fun `nothing follows a list, and its choices are words`() {
        val greedy = assertFailsWith<CommandDefinitionException> {
            command<Audience>("tag") {
                val tags = argument("tags", list(word()))
                val silent = argument("silent", boolean())
                executes { "${tags()} ${silent()}" }
            }.definition
        }
        val phrase = assertFailsWith<CommandDefinitionException> {
            command<Audience>("color") {
                val colors = argument("colors", list(choice("light blue")))
                executes { colors() }
            }.definition
        }

        assertEquals(
            "Command '/tag <tags> <silent>': nothing can follow the greedy argument <tags>",
            greedy.message,
        )
        assertEquals(
            "Command '/color <colors>': 'light blue' is not a word; declare it with literal",
            phrase.message,
        )
    }
}
