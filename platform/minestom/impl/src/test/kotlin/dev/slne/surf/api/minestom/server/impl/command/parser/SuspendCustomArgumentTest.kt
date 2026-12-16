package dev.slne.surf.api.minestom.server.impl.command.parser

import com.mojang.brigadier.StringReader
import dev.slne.surf.api.minestom.command.args.SuspendCustomArgument
import dev.slne.surf.api.minestom.command.argument.IntegerArgument
import dev.slne.surf.api.minestom.command.exception.CommandFailureException
import kotlinx.coroutines.*
import net.kyori.adventure.identity.Identity
import net.kyori.adventure.text.Component
import net.minestom.server.command.CommandSender
import net.minestom.server.tag.TagHandler
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tests [SuspendCustomArgument] through the `rawType` of
 * [dev.slne.surf.api.minestom.command.argument.Argument.toDefinition].
 */
class SuspendCustomArgumentTest {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val sender = StubSender()

    @AfterEach
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun `parsing returns a deferred that runs the suspending parser on its first await`() {
        val runs = AtomicInteger()
        val argument = SuspendCustomArgument(IntegerArgument("amount"), scope = { scope }) { info ->
            runs.incrementAndGet()
            delay(1)
            info.currentInput * 2
        }

        val parsed = argument.parse("4")

        assertEquals(0, runs.get())
        assertEquals(8, runBlocking { parsed.await() })
        assertEquals(1, runs.get())
    }

    @Test
    fun `parsing without an await leaves nothing registered in the scope`() {
        val argument = SuspendCustomArgument(IntegerArgument("amount"), scope = { scope }) { info ->
            info.currentInput
        }

        repeat(100) { argument.parse("4") }

        assertEquals(0, scope.coroutineContext.job.children.count())
    }

    @Test
    fun `the info carries the sender, the raw input and the parsed base value`() {
        val argument = SuspendCustomArgument(IntegerArgument("amount"), scope = { scope }) { info ->
            Triple(info.sender, info.input, info.currentInput)
        }

        val (capturedSender, input, currentInput) = runBlocking { argument.parse("007").await() }

        assertEquals(sender, capturedSender)
        assertEquals("007", input)
        assertEquals(7, currentInput)
    }

    @Test
    fun `a failure of the parser surfaces from await`() {
        val argument = SuspendCustomArgument<Int, Int>(
            IntegerArgument("amount"),
            scope = { scope },
        ) {
            throw CommandFailureException(Component.text("bad value"))
        }

        val failure = assertThrows(CommandFailureException::class.java) {
            runBlocking { argument.parse("4").await() }
        }

        assertEquals(Component.text("bad value"), failure.component)
    }

    private fun <T> SuspendCustomArgument<T, Int>.parse(input: String): Deferred<T> {
        return toDefinition().rawType.parse(StringReader(input), sender)
    }

    private class StubSender : CommandSender {
        override fun identity(): Identity = Identity.nil()

        override fun tagHandler(): TagHandler = TagHandler.newHandler()
    }
}
