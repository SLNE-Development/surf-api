package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0039: a suspending player executor on its default scope starts on the plugin's main
 * dispatcher, which on a regionised server is the global region, and that thread does not own the
 * player who sent the command.
 *
 * The bot sends `/fr0039`, a command of the probe whose `playerExecutorSuspend` body records
 * whether its thread owns the sender. Runs on the SurfCanvas jar only.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0039ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        ReproServer.abortUnlessSurfCanvas()
        scenario = ReproServer.start("repro-fr0039")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a suspending player executor on the default scope runs on the thread of the sender`() {
        val bot = scenario.connect("ExecutorOwner")

        bot.runCommand("fr0039")

        val state = probe.awaitReply("fr0039-state") { reply -> !reply.startsWith("runs=0") }

        assertTrue(state.startsWith("runs=1"), "The command's executor never ran once: $state")
        assertTrue(
            "owned=true" in state,
            "The executor body must run on the thread of the sender, but the probe saw: $state",
        )
    }
}
