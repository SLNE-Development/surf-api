package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0064: `editInventory` loads the player's tag through the server's data fixers, which
 * leave the `DataVersion` entry untouched, and writes it back without stamping the current
 * version, so the file holds current-format data under a stale version, or under none, and the
 * fixers run again on the next join.
 *
 * The probe makes a no-op edit for an offline player without a data file and for one whose file
 * carries an older version, and reads the file's `DataVersion` before and after.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0064ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0064")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `an edited offline player without a file is written with the current data version`() {
        val reply = probe.request("offline-data-version", "missing", "NoDatFile")

        assertWrittenWithCurrentVersion(reply)
    }

    @Test
    fun `an edited offline player with an older file is written with the current data version`() {
        assertWrittenWithCurrentVersion(probe.request("offline-data-version", "old", "OldDatFile"))
    }

    private fun assertWrittenWithCurrentVersion(reply: String) {
        val words = reply.split(' ').associate { word ->
            word.substringBefore('=') to word.substringAfter('=')
        }

        assertEquals(
            words.getValue("current"),
            words.getValue("after"),
            "The DataVersion of the file after the edit; the probe saw: $reply",
        )
    }
}
