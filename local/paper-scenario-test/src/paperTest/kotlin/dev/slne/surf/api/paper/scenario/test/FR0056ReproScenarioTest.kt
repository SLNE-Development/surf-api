package dev.slne.surf.api.paper.scenario.test

import org.geysermc.mcprotocollib.protocol.data.game.entity.type.EntityType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0056: an area visualizer that takes its points' height from the highest block resolves the
 * pending points of a chunk from the chunk of whatever world a viewer receives with the same
 * chunk coordinates, so a viewer in the nether fixes the overworld outline at nether heights.
 *
 * One bot stands in the overworld, far from the outline; another is a viewer in the nether. The
 * outline is an overworld area, so its heights are the overworld's highest block plus one. The
 * nether bot arrives at the same coordinates first, then the overworld bot arrives, and every
 * block display the overworld bot receives must sit at the overworld's height.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0056ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0056")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `the overworld outline keeps its heights when a nether viewer loads its chunks`() {
        val nether = probe.worlds().first { world -> world.endsWith("nether") }
        val overworldHeight = probe.request("area-expected-y", WORLD, COLUMN_X, COLUMN_Z).toInt()
        val netherHeight = probe.request("area-expected-y", nether, COLUMN_X, COLUMN_Z).toInt()

        assertNotEquals(overworldHeight, netherHeight, "The two worlds need different heights")

        val overworldBot = scenario.connect(OVERWORLD_VIEWER)
        scenario.connect(NETHER_VIEWER)
        probe.setGameMode(NETHER_VIEWER, "CREATIVE")

        probe.request(
            "area-visualize",
            WORLD,
            OUTLINE_START_X,
            COLUMN_Z,
            OUTLINE_END_X,
            COLUMN_Z,
            OVERWORLD_VIEWER,
            NETHER_VIEWER,
        )
        Thread.sleep(RECOMPUTE_MILLIS)

        probe.teleportToWorld(NETHER_VIEWER, nether, BlockPosition(COLUMN_X, NETHER_Y, COLUMN_Z))
        Thread.sleep(CHUNKS_ARRIVE_MILLIS)

        probe.teleport(OVERWORLD_VIEWER, BlockPosition(COLUMN_X, OVERWORLD_Y, COLUMN_Z))
        overworldBot.awaitEntitySpawn(EntityType.BLOCK_DISPLAY, "a point of the outline") { true }
        Thread.sleep(CHUNKS_ARRIVE_MILLIS)

        val heights = overworldBot.entitySpawns(EntityType.BLOCK_DISPLAY)
            .map { spawn -> spawn.blockPosition.y }
            .groupingBy { height -> height }
            .eachCount()

        assertEquals(
            mapOf(overworldHeight to heights.values.sum()),
            heights,
            "Every point must sit at the overworld height $overworldHeight, not at the nether " +
                "height $netherHeight; the heights the overworld viewer was shown, with counts",
        )
    }

    private companion object {

        const val WORLD = "world"

        const val OVERWORLD_VIEWER = "AreaOverworld"

        const val NETHER_VIEWER = "AreaNether"

        /**
         * Both viewers stand on the outline, far beyond the view distance of the spawn the
         * overworld viewer joins at.
         */
        const val COLUMN_X = 645

        const val COLUMN_Z = 640

        const val OUTLINE_START_X = 640

        const val OUTLINE_END_X = 700

        const val OVERWORLD_Y = -60

        const val NETHER_Y = 100

        /**
         * The visualizer computes its outline in a coroutine, which has to finish before a viewer
         * receives a chunk.
         */
        const val RECOMPUTE_MILLIS = 2_000L

        const val CHUNKS_ARRIVE_MILLIS = 3_000L
    }
}
