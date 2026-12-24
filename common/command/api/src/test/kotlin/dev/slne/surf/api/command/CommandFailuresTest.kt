package dev.slne.surf.api.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.messages.Colors
import dev.slne.surf.api.messages.adventure.plain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.format.NamedTextColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class CommandFailuresTest {

    private val message = Component.text("The shop is closed.", NamedTextColor.GOLD)
    private val context = FakeArgumentContext(argumentInput = "12")

    @Test
    fun `fail throws a syntax exception whose message carries the component`() {
        val failure = assertFailsWith<CommandSyntaxException> {
            with(context) { fail(message) }
        }

        assertEquals(message, componentOf(failure))
        assertEquals("The shop is closed.", failure.rawMessage.string)
    }

    @Test
    fun `fail with a builder block puts the error prefix before the message`() {
        val failure = assertFailsWith<CommandSyntaxException> {
            with(context) { fail { error("The shop is closed.") } }
        }
        val component = componentOf(failure)

        assertEquals(Colors.ERROR_PREFIX, component.children().first())
        assertEquals(Colors.ERROR_PREFIX.plain() + "The shop is closed.", component.plain())
    }

    @Test
    fun `commandFailure returns the exception without a context and without throwing it`() {
        val failure = commandFailure(message)

        assertEquals(message, componentOf(failure))
    }

    @Test
    fun `an executor can fail, also inside scope functions and a nested builder`() = runTest {
        val executors = listOf<suspend SurfCommandContext<Audience>.() -> Unit>(
            { fail(message) },
            { withContext(Dispatchers.Default) { fail(message) } },
            { coroutineScope { fail(message) } },
            { runCatching { fail(message) }.getOrThrow() },
            { fail { fail(message) } },
        )

        for (executor in executors) {
            val failure = assertFailsWith<CommandSyntaxException> { executor(context) }

            assertEquals(message, componentOf(failure))
        }
    }

    @Test
    fun `map, parse and filter can fail`() = runTest {
        val types = listOf(
            integer().map { number -> if (number > 0) fail(message) else number },
            integer().parse { number -> if (number > 0) fail(message) else number },
            integer().filter { number -> if (number > 0) fail(message) else true },
        )

        for (type in types) {
            val failure = assertFailsWith<CommandSyntaxException> { type.resolve(context, 12) }

            assertEquals(message, componentOf(failure))
        }
    }

    @Test
    fun `a suggestion provider can fail`() = runTest {
        val type = integer().suggests { fail(message) }
        val provider = type.suggestions.providers.single()

        val failure = assertFailsWith<CommandSyntaxException> {
            provider(RecordingSuggestionContext())
        }

        assertEquals(message, componentOf(failure))
    }

    @Test
    fun `a function that declares the context can fail wherever a command runs`() = runTest {
        val type = integer().suggests {
            requireOpen()
            emptyList()
        }
        val provider = type.suggestions.providers.single()

        assertFailsWith<CommandSyntaxException> { with(context) { requireOpen() } }
        assertFailsWith<CommandSyntaxException> { provider(RecordingSuggestionContext()) }
    }

    context(_: CommandFailureContext)
    private fun requireOpen() {
        fail(message)
    }

    private fun integer(): CommandArgumentType<Audience, Int> {
        return nativeArgument("brigadier:integer") { IntegerArgumentType.integer() }
    }

    private fun componentOf(failure: CommandSyntaxException): Component {
        return assertIs<ComponentLike>(failure.rawMessage).asComponent()
    }
}
