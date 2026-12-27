package dev.slne.surf.api.command.impl

import dev.slne.surf.api.command.argument.word
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.map
import dev.slne.surf.api.command.parse
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.assertEquals

class CommandCancellationTest {

    private val runs = AtomicInteger()

    @Test
    fun `a run whose entity is gone while it resolves an argument runs no further`() {
        lateinit var parser: Continuation<String>
        val resolved = AtomicInteger()
        val command = RunnableCommand(
            command("warp") {
                val first = argument(
                    "first",
                    word().parse { suspendCoroutine { continuation -> parser = continuation } },
                )
                val second = argument(
                    "second",
                    word().map { text -> text.also { resolved.incrementAndGet() } },
                )

                executes { runs.addAndGet(first().length + second().length) }
            },
        )
        val source = TestSource(TestSender(), thread = RetiredDispatcher)

        command.execute("warp a b", source)
        parser.resume("a")

        assertEquals(0, resolved.get())
        assertEquals(0, runs.get())
        assertEquals(emptyList(), source.reports.toList())
    }

    @Test
    fun `a run whose entity is gone while it resolves its last argument does not start`() {
        lateinit var parser: Continuation<String>
        val command = RunnableCommand(
            command("warp") {
                val name = argument(
                    "name",
                    word().parse { suspendCoroutine { continuation -> parser = continuation } },
                )

                executes { runs.addAndGet(name().length) }
            },
        )

        command.execute("warp a", TestSource(TestSender(), thread = RetiredDispatcher))
        parser.resume("a")

        assertEquals(0, runs.get())
    }

    @Test
    fun `a run whose entity is gone before it starts ends silently`() {
        val command = RunnableCommand(command("warp") { executes { runs.incrementAndGet() } })
        val source = sourceOn(RetiredDispatcher)

        assertEquals(1, command.execute("warp", source))

        assertEquals(emptyList(), source.reports.toList())
        assertEquals(0, runs.get())
    }

    @Test
    fun `a command that runs while the server stops ends silently`() {
        val command = RunnableCommand(command("wait") { executes { awaitCancellation() } })
        val source = sourceWith()
        val events = CapturedLog.during {
            command.execute("wait", source)
            command.scope.cancel()
            command.awaitRuns()
        }

        assertEquals(emptyList(), source.reports.toList())
        assertEquals(emptyList(), events)
    }

    /**
     * A thread whose entity is gone: it cancels the run and lets it finish elsewhere, as Paper's
     * entity dispatcher does.
     */
    private object RetiredDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            context.cancel()
            block.run()
        }
    }
}
