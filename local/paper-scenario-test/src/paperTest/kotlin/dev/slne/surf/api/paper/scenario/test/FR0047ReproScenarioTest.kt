package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0047: an async pagination source completes its future on the thread that finishes the load,
 * and Inventory Framework renders the page on the completing thread, so the item factory runs on a
 * thread that does not own the viewer.
 *
 * The probe's paginated view takes its pages from `suspendSource(scope)` and records, for each
 * element its factory renders, whether the rendering thread owns the viewer. Runs on the
 * SurfCanvas jar only.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0047ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        ReproServer.abortUnlessSurfCanvas()
        scenario = ReproServer.start("repro-fr0047")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a suspend source page is rendered on a thread that owns the viewer`() {
        val bot = scenario.connect("PageViewer")

        probe.request("fr0047-open", "PageViewer")
        bot.awaitOpenContainer()

        val state = probe.awaitReply("fr0047-state") { reply -> !reply.startsWith("renders=0") }

        assertFalse(state.startsWith("renders=0"), "The view rendered no element: $state")
        assertTrue(
            "owned=false" !in state,
            "Every element must be rendered on a thread that owns the viewer, but the probe saw: " +
                state,
        )
    }
}
