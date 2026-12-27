package dev.slne.surf.api.command.impl

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.map
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.time.Duration.Companion.milliseconds

private const val FAILED = "command.failed"

class CommandForeignFailureTest {

    @Test
    fun `an exception of an executor is logged once with the owner and the line`() {
        val error = IllegalStateException("boom")
        val command = RunnableCommand(command("warp") { executes { throw error } })
        val source = sourceWith()

        val events = CapturedLog.during { assertEquals(1, command.execute("warp", source)) }

        val event = events.single()
        assertEquals(error, event.thrown)
        assertEquals("The command line 'warp' of Test failed.", event.message.formattedMessage)
        assertEquals(FAILED, translationKeyOf(source.reports.single()))
    }

    @Test
    fun `an exception of executesResult reaches Brigadier as a failed command`() {
        val command = RunnableCommand(command("warp") { executesResult { error("boom") } })
        val source = sourceWith()

        val events = CapturedLog.during {
            val failure = assertFailsWith<CommandSyntaxException> {
                command.execute("warp", source)
            }

            assertEquals(FAILED, translationKeyOf(failure))
        }

        assertEquals(1, events.size)
        assertEquals(emptyList(), source.reports.toList())
    }

    @Test
    fun `an exception of an argument is logged once`() {
        val command = RunnableCommand(
            command("warp") {
                val name = argument("name", word().map { text -> text.also { error("boom") } })

                executes { name() }
            },
        )
        val source = sourceWith()

        val events = CapturedLog.during { command.execute("warp spawn", source) }

        assertIs<IllegalStateException>(events.single().thrown)
        assertEquals(FAILED, translationKeyOf(source.reports.single()))
    }

    @Test
    fun `an error is reported like an exception`() {
        val command = RunnableCommand(command("warp") { executes { TODO() } })
        val source = sourceWith()

        val events = CapturedLog.during { command.execute("warp", source) }

        assertIs<NotImplementedError>(events.single().thrown)
        assertEquals(FAILED, translationKeyOf(source.reports.single()))
    }

    @Test
    fun `a timeout inside a command is an error of the command`() {
        val command = RunnableCommand(
            command("warp") {
                executes { withTimeout(1.milliseconds) { awaitCancellation() } }
            },
        )
        val source = sourceWith()

        val events = CapturedLog.during {
            command.execute("warp", source)
            command.awaitRuns()
        }

        assertIs<TimeoutCancellationException>(events.single().thrown)
        assertEquals(FAILED, translationKeyOf(source.reports.single()))
    }
}
