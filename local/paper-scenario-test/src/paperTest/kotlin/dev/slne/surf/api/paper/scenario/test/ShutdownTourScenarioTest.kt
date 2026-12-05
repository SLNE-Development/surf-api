package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.abort
import org.junit.jupiter.api.extension.ExtendWith
import java.nio.file.Files
import java.time.Duration

/**
 * Stops a server that has bots online, a scheduled task, Redis sync structures and a NATS service
 * handler active, and reads how it went down.
 *
 * The probe keeps a scheduled task beating into a Redis sync value and a sync set; the NATS test
 * plugin serves a service whose handler answers a call through the broker. After the server
 * stopped, the console log of the whole run must hold no finding (a failed context, an unhandled
 * coroutine exception, an `ERROR` line, a stack frame), and the last thread dump taken before the
 * process exited must hold no non-daemon thread besides those of the JVM, the server, LuckPerms,
 * spark and bStats.
 *
 * Run on the Paper jar and on the SurfCanvas jar; the tour prints which jar it runs.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
@ExtendWith(TourReport::class)
class ShutdownTourScenarioTest {

    private lateinit var tour: TourServer

    private lateinit var log: TourLog

    private val server get() = tour.server

    private val probe get() = tour.probe

    private val jarName get() = server.directory.serverJarName

    private var dumps: ThreadDumps? = null

    private var beforeStop: ThreadDumps.Dump? = null

    @BeforeAll
    fun startServer() {
        tour = TourServer.start()
        log = TourLog(server)

        TourReport.begin(
            server.directory.path,
            ShutdownTourScenarioTest::class.java.simpleName,
            jarName,
        )
    }

    @AfterAll
    fun stopServer() {
        if (::tour.isInitialized) {
            log.saveConsole("$jarName-shutdown-tour")
            tour.close()
        }
    }

    @Test
    @Order(1)
    fun `the scheduled task beats and the sync structures replicate through Redis`() = log.step {
        tour.connect("ShutdownOne")
        tour.connect("ShutdownTwo")
        probe.addTourName("ShutdownOne")
        probe.addTourName("ShutdownTwo")

        awaitUntil("the scheduled task to beat twice") {
            probe.tourState().getValue("beats").toInt() >= 2
        }

        val state = probe.tourState()

        assertEquals("ShutdownOne,ShutdownTwo", state["names"], "$state")
        assertEquals("ShutdownOne,ShutdownTwo", state["remoteNames"], "$state")
        assertTrue(state.getValue("remote").toLong() >= 1, "$state")
    }

    @Test
    @Order(2)
    fun `a call through NATS reaches the handler of the service`() = log.step {
        val from = server.mark()

        server.sendConsoleCommand("natstest find ShutdownOne")

        val line = server.awaitLine("the NATS call's answer", from = from) { logged ->
            "find -> " in logged
        }

        assertTrue("ShutdownOne on paper:" in line, line)
    }

    @Test
    @Order(3)
    fun `the server stops within a minute with everything active`() = log.step {
        val attached = ThreadDumps.attach(server, tour.inputs.javaLauncher)
        beforeStop = attached?.take()
        saveDump("before-stop", beforeStop)

        dumps = attached
        attached?.start()
        server.sendConsoleCommand("stop")

        val deadline = System.nanoTime() + STOP_TIMEOUT.toNanos()

        while (server.isRunning && System.nanoTime() < deadline) {
            Thread.sleep(POLL_MILLIS)
        }

        attached?.stop()

        if (server.isRunning) {
            server.kill()
            server.fail("The server did not exit within ${STOP_TIMEOUT.toSeconds()}s of the stop.")
        }
    }

    @Test
    @Order(4)
    fun `no unexpected non-daemon thread is left in the last thread dump before the exit`() {
        val taken = dumps
            ?: abort("No thread dump could be taken: jcmd or the server is not found.")
        val disabling = server.lines().indexOfFirst { DISABLING_SURF in it }

        println("Before the stop, non-daemon threads: ${beforeStop?.nonDaemonThreads()}")

        check(disabling >= 0) { "The log never says that surf-api was disabled." }

        val dump = taken.dumps.lastOrNull { it.lineCount > disabling }
            ?: server.fail(
                "No dump was taken after surf-api was disabled (line $disabling); " +
                    "${taken.dumps.size} dumps came earlier.",
            )

        saveDump("last-before-exit", dump)
        println(
            "${taken.dumps.size} dumps during the stop; the last one was taken after log line " +
                "${dump.lineCount} of ${server.mark()}. Non-daemon threads: " +
                "${dump.nonDaemonThreads()}",
        )

        failOnFindings(
            "The last thread dump before the exit holds non-daemon threads of no known owner:",
            dump.unexpectedThreads(),
        )
    }

    @Test
    @Order(5)
    fun `the console of the whole run holds no finding`() {
        failOnFindings("The console logged findings:", log.unclaimedFindings())

        for (note in log.notes()) {
            println("NOTE (known server noise, not a finding): $note")
        }
    }

    private fun saveDump(name: String, dump: ThreadDumps.Dump?) {
        if (dump == null) return

        val folder = TourLog.reportFolder(server.directory.path)

        Files.writeString(folder.resolve("$jarName-shutdown-$name-threads.txt"), dump.text)
    }

    private fun awaitUntil(description: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos()

        while (!condition()) {
            if (System.nanoTime() > deadline) {
                server.fail("Waited for $description.")
            }

            Thread.sleep(POLL_MILLIS)
        }
    }

    private companion object {

        val STOP_TIMEOUT: Duration = Duration.ofSeconds(60)

        val AWAIT_TIMEOUT: Duration = Duration.ofSeconds(15)

        const val POLL_MILLIS = 100L

        const val DISABLING_SURF = "Disabling surf-paper-api"
    }
}
