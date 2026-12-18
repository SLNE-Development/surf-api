package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * Checks that surf-api's `computeHighestYBlock` returns the heights of a world from an async
 * thread: on Folia and SurfCanvas the heightmap may only be read on the thread that owns the chunk.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HighestYScenarioTest {

    private lateinit var scenario: ScenarioServer

    private val probe get() = scenario.probe

    private val world get() = scenario.worldName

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
    fun `an async call returns the height of every column in the order asked`() {
        probe.setBlock(world, BlockPosition(3, RAISED_ORIGIN, 5), "STONE")
        probe.setBlock(world, BlockPosition(-17, RAISED_NEGATIVE, -33), "STONE")
        probe.setBlock(world, BlockPosition(200, RAISED_FAR, 200), "STONE")

        val heights = probe.highestY(
            world,
            listOf(3 to 5, -100 to 100, -17 to -33, 200 to 200, 4 to 5),
        )

        assertEquals(listOf(RAISED_ORIGIN, SURFACE, RAISED_NEGATIVE, RAISED_FAR, SURFACE), heights)
    }

    private companion object {

        /**
         * The grass layer of the flat world, its highest block.
         */
        const val SURFACE = -61

        /**
         * The Y of the stone block placed in chunk 0/0.
         */
        const val RAISED_ORIGIN = -50

        /**
         * The Y of the stone block placed in chunk -2/-3.
         */
        const val RAISED_NEGATIVE = -40

        /**
         * The Y of the stone block placed in chunk 12/12, far from the spawn.
         */
        const val RAISED_FAR = -55
    }
}
