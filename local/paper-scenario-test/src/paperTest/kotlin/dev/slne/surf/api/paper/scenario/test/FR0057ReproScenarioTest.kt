package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0057: `TimeHandler` marks a world as skipping before the skip loop and releases the mark only
 * when the loop succeeds, so a skip that is cancelled leaves its world `ALREADY_SKIPPING` until the
 * server restarts.
 *
 * The probe cancels a running skip of the world and asks for another one.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0057ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0057")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a world can be skipped again after a running skip was cancelled`() {
        val reply = probe.request("skip-cancel", "world")

        assertEquals("second=SUCCESS", reply, "The result of the skip after the cancelled one")
    }
}
