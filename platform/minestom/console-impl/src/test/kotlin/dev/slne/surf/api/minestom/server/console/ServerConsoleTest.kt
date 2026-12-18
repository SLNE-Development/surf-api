package dev.slne.surf.api.minestom.server.console

import org.junit.jupiter.api.AfterEach
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ServerConsoleTest {
    private val typed = PipedOutputStream()
    private val input = PipedInputStream(typed)
    private val originalInput = System.`in`
    private val originalJline = System.getProperty(JLINE_PROPERTY)

    private val commands = LinkedBlockingQueue<String>()
    private val stopRequests = LinkedBlockingQueue<Unit>()
    private var console: ServerConsole? = null

    @AfterEach
    fun tearDown() {
        console?.stopping()
        typed.close()
        System.setIn(originalInput)

        if (originalJline == null) {
            System.clearProperty(JLINE_PROPERTY)
        } else {
            System.setProperty(JLINE_PROPERTY, originalJline)
        }
    }

    @Test
    fun `runs trimmed non-blank lines as commands`() {
        start(terminal = false)

        type("  say hello  \n\n   \nstop\n")

        assertEquals("say hello", commands.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        assertEquals("stop", commands.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS))
    }

    @Test
    fun `does not request a stop when plain input ends`() {
        start(terminal = false)

        type("say hello\n")
        assertNotNull(commands.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS))
        typed.close()

        assertNull(stopRequests.poll(QUIET_MILLIS, TimeUnit.MILLISECONDS))
    }

    @Test
    fun `requests a stop when the terminal reads the end of stdin`() {
        // The system terminal reads the process's stdin, not System.in. The test worker's stdin is
        // at its end, so the terminal sees the end of the input at once.
        start(terminal = true)

        assertNotNull(stopRequests.poll(TIMEOUT_SECONDS, TimeUnit.SECONDS))
    }

    private fun start(terminal: Boolean) {
        if (!terminal) {
            System.setIn(input)
        }

        System.setProperty(JLINE_PROPERTY, terminal.toString())

        val console = ServerConsole(
            runCommand = commands::add,
            requestStop = { stopRequests.add(Unit) },
            threadName = "test-console",
        )
        this.console = console
        console.start()
    }

    private fun type(text: String) {
        typed.write(text.toByteArray())
        typed.flush()
    }

    private companion object {
        const val JLINE_PROPERTY = "terminal.jline"
        const val TIMEOUT_SECONDS = 5L
        const val QUIET_MILLIS = 300L
    }
}
