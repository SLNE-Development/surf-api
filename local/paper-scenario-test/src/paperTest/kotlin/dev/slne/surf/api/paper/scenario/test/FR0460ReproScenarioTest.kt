package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0460: `restoreVehicle` snapped only the root vehicle to the target, so its passengers kept
 * the coordinates they were captured at. On a regionised server that adds the root and then throws
 * for the first passenger, because another region owns the captured position.
 *
 * The probe captures a boat with two passengers, removes it, restores the capture elsewhere and
 * reports how far the passengers are from the boat right after the restore.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0460ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0460")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `passengers arrive at the target with the root vehicle`() {
        val reply = probe.request("fr0460-restore-vehicle", WORLD, 4, 4, 12, 4)

        assertPassengersAtRoot(reply)
    }

    @Test
    fun `a restore in another region does not throw`() {
        ReproServer.abortUnlessSurfCanvas()

        val reply = probe.request("fr0460-restore-vehicle", WORLD, 4, 4, FAR, FAR)

        assertPassengersAtRoot(reply)
    }

    private fun assertPassengersAtRoot(reply: String) {
        assertFalse(reply.startsWith("threw"), "The restore failed: $reply")

        val passengers = reply.substringAfter("passengers=").substringBefore(' ').toInt()
        val distance = reply.substringAfter("distance=").toDouble()

        assertEquals(EXPECTED_PASSENGERS, passengers, "The passengers of the restored boat")
        assertTrue(distance <= MAX_SEAT_DISTANCE, "A passenger is $distance blocks from its boat")
    }

    private companion object {

        const val WORLD = "world"

        const val FAR = 4004

        const val EXPECTED_PASSENGERS = 2

        const val MAX_SEAT_DISTANCE = 2.0
    }
}
