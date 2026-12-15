package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ReproJournal
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import kotlin.io.path.readLines

/**
 * FR-0045: `onCloseChanged`, which the documentation names the hook for persisting what the
 * player configured, runs only when surf-api disables, after the plugin that owns the view was
 * disabled and its context closed, so a save in the hook cannot use the plugin any more.
 *
 * A bot opens a probe view with a toggle button and toggles it; the server stops with the view
 * still open. The probe journals its own disable phase and, from the hook, whether the probe is
 * still enabled and its coroutine scope still active.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0045ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0045")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `the close hook of an open view runs before its plugin is disabled`() {
        val bot = scenario.connect("ViewCloser")

        probe.request("fr0045-open", "ViewCloser")
        bot.awaitOpenContainer()
        bot.click(TOGGLE_SLOT)

        val toggled = probe.awaitReply("top-slot", "ViewCloser", TOGGLE_SLOT) { reply ->
            reply == TOGGLED_ITEM
        }
        assertEquals(TOGGLED_ITEM, toggled, "The click did not toggle the button")

        scenario.stop()

        val journal = scenario.directory.resolve(ReproJournal.FILE).readLines()
        val hook = journal.indexOfFirst { line -> line.startsWith("closeChanged") }
        val disable = journal.indexOf("disable")

        assertTrue(disable >= 0, "The probe never journaled its disable phase: $journal")
        assertTrue(
            hook in 0 until disable,
            "onCloseChanged must run before the probe's disable phase, but the journal says: " +
                "$journal",
        )
        assertTrue(
            "scopeActive=true" in journal[hook],
            "onCloseChanged must run while the probe's coroutine scope is still active: " +
                journal[hook],
        )
        assertTrue(
            "value=true" in journal[hook],
            "onCloseChanged must receive the state the player toggled to: ${journal[hook]}",
        )
    }

    private companion object {

        /**
         * The first slot of the view's first row, where the probe places the toggle button.
         */
        const val TOGGLE_SLOT = 0

        const val TOGGLED_ITEM = "LIME_DYE:1"
    }
}
