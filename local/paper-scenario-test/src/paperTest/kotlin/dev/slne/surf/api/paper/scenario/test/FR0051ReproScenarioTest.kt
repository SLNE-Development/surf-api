package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0051: an eager `@SurfConfig` with a `Location` that names a world fails the plugin's load,
 * because the file is read in Paper's load phase, before any world exists.
 *
 * The probe declares such a config with a `ConfigLocation`. The test stores a location in the
 * world through the config handle, as an admin command would, restarts the server, and expects the
 * probe to load again.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0051ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0051")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a plugin loads again after a location with a world was saved in its eager config`() {
        val world = probe.world().substringBefore(' ')

        assertEquals(world, probe.request("fr0051-save-spawn", world))

        scenario.stop()
        scenario.start()

        val failures = scenario.server.lines().filter { line ->
            FAILURE_MARKERS.any { marker -> marker in line }
        }

        assertEquals(
            emptyList<String>(),
            failures,
            "The probe must load with the saved location, but its load failed",
        )
        assertEquals(world, probe.world().substringBefore(' '))
    }

    private companion object {

        val FAILURE_MARKERS = listOf(
            "PluginContextException",
            "Could not deserialize org.bukkit.Location",
            "unknown world",
        )
    }
}
