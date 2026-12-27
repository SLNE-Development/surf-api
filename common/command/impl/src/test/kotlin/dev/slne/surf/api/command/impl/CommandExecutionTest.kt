package dev.slne.surf.api.command.impl

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.command
import dev.slne.surf.api.command.fail
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.yield
import net.kyori.adventure.text.Component
import org.junit.jupiter.api.Test
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private const val MANY_RUNS = 100_000

class CommandExecutionTest {

    private val refusal = Component.text("No.")

    @Test
    fun `executes returns 1 in 100,000 runs that yield, whether they succeed or fail`() {
        val runs = AtomicInteger()
        val command = RunnableCommand(
            command("warp") {
                executes {
                    yield()
                    if (runs.incrementAndGet() % 2 == 0) fail(refusal)
                }
            },
        )
        val source = sourceWith()
        val parsed = command.dispatcher.parse("warp", source)

        repeat(MANY_RUNS) {
            assertEquals(1, command.dispatcher.execute(parsed))
        }
        command.awaitRuns()

        assertEquals(MANY_RUNS, runs.get())
        assertEquals(MANY_RUNS / 2, source.reports.size)
    }

    @Test
    fun `executesResult returns the number of its executor`() {
        val command = RunnableCommand(command("warp") { executesResult { 7 } })

        assertEquals(7, command.execute("warp"))
    }

    @Test
    fun `executesResult reports 1 when it has to change threads and runs there`() {
        val runs = AtomicInteger()
        val command = RunnableCommand(command("warp") { executesResult { runs.addAndGet(7) } })
        val dispatcher = QueuedDispatcher()

        assertEquals(1, command.execute("warp", sourceOn(dispatcher)))
        assertEquals(0, runs.get())

        dispatcher.runQueued()

        assertEquals(7, runs.get())
    }

    @Test
    fun `a run that another thread completes before the call returns still reports 1`() {
        val command = RunnableCommand(command("warp") { executesResult { 7 } })

        assertEquals(1, command.execute("warp", sourceOn(JoinedThreadDispatcher)))
    }

    @Test
    fun `a failure on another thread before the call returns goes to the reporter`() {
        val command = RunnableCommand(command("warp") { executesResult { fail(refusal) } })
        val source = sourceOn(JoinedThreadDispatcher)

        assertEquals(1, command.execute("warp", source))
        assertEquals(refusal, componentOf(source.reports.single()))
    }

    @Test
    fun `a failure of executesResult after the call returned goes to the reporter`() {
        val command = RunnableCommand(command("warp") { executesResult { fail(refusal) } })
        val dispatcher = QueuedDispatcher()
        val source = sourceOn(dispatcher)

        assertEquals(1, command.execute("warp", source))
        dispatcher.runQueued()

        assertEquals(refusal, componentOf(source.reports.single()))
    }

    @Test
    fun `a failure of executesResult inside the call reaches Brigadier`() {
        val command = RunnableCommand(command("warp") { executesResult { fail(refusal) } })
        val source = sourceWith()

        val failure = assertFailsWith<CommandSyntaxException> { command.execute("warp", source) }

        assertEquals(refusal, componentOf(failure))
        assertEquals(emptyList(), source.reports.toList())
    }

    @Test
    fun `a failure of executes goes to the reporter and the command reports 1`() {
        val command = RunnableCommand(command("warp") { executes { fail(refusal) } })
        val source = sourceWith()

        assertEquals(1, command.execute("warp", source))

        assertEquals(refusal, componentOf(source.reports.single()))
    }

    @Test
    fun `a run starts where it was called and resumes on the thread of its source`() {
        val threads = ArrayList<Thread>()
        val command = RunnableCommand(
            command("warp") {
                executes {
                    threads += Thread.currentThread()
                    yield()
                    threads += Thread.currentThread()
                }
            },
        )
        val executor = Executors.newSingleThreadExecutor()
        val sourceThread = executor.submit<Thread> { Thread.currentThread() }.get()

        executor.asCoroutineDispatcher().use { dispatcher ->
            command.execute("warp", TestSource(TestSender(), thread = dispatcher))
            command.awaitRuns()
        }

        assertEquals(listOf(Thread.currentThread(), sourceThread), threads)
    }
}
