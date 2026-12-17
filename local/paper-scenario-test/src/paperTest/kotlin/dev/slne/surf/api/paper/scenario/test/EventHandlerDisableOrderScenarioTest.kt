package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.DisableOrderEvent
import dev.slne.surf.api.paper.scenario.probe.DisableOrderHook
import dev.slne.surf.api.paper.scenario.probe.DisableOrderLog
import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * Checks that a plugin's `@SurfEventHandler` beans receive no event once its disable phase started.
 *
 * The probe's listener logs every [DisableOrderEvent]. The test fires one while the probe runs, to
 * show that the listener is registered, and stops the server. The probe's disable hook fires one
 * more, so a listener that is still registered at that point logs it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EventHandlerDisableOrderScenarioTest {

    private lateinit var scenario: ScenarioServer

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `an event handler bean receives no event after the disable hooks started`() {
        val probe = scenario.probe

        probe.request("fire-disable-order-event")
        probe.awaitEvent(DisableOrderLog.HANDLED_EVENT, DisableOrderEvent.RUNNING)

        val beforeStop = scenario.server.mark()

        scenario.stop()

        probe.awaitEvent(DisableOrderHook.HOOK_DONE_EVENT, DisableOrderEvent.DISABLE, beforeStop)

        val handledInDisable = scenario.server.lines()
            .drop(beforeStop)
            .filter { line -> HANDLED_IN_DISABLE in line }

        assertEquals(emptyList<String>(), handledInDisable)
    }

    private companion object {

        const val HANDLED_IN_DISABLE =
            "${ProbeProtocol.EVENT} ${DisableOrderLog.HANDLED_EVENT} ${DisableOrderEvent.DISABLE}"
    }
}
