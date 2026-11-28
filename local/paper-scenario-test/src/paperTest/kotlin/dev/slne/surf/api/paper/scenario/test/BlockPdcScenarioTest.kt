package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * Checks surf-api's block persistent data containers: destroying a block clears its data, and the
 * data stays in the chunk under surf-api's namespace across a restart.
 *
 * The expected chunk keys are literals: data written by earlier surf-api versions must stay
 * readable, so the namespace and the key format must never change.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BlockPdcScenarioTest {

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
    fun `an explosion clears the data of the block it destroys and of no other`() {
        probe.setBlock(world, EXPLODED, "DIRT")
        probe.setBlock(world, UNTOUCHED, "DIRT")
        probe.storeBlockData(world, EXPLODED, "exploded")
        probe.storeBlockData(world, UNTOUCHED, "untouched")

        assertEquals(
            setOf(EXPLODED_CHUNK_KEY, UNTOUCHED_CHUNK_KEY),
            probe.chunkDataKeys(world, EXPLODED).toSet(),
        )

        probe.explode(world, EXPLODED, EXPLOSION_POWER)

        assertNull(probe.blockData(world, EXPLODED))
        assertEquals("untouched", probe.blockData(world, UNTOUCHED))
        assertEquals(listOf(UNTOUCHED_CHUNK_KEY), probe.chunkDataKeys(world, UNTOUCHED))
    }

    @Test
    fun `block data survives a restart under surf-api's namespace`() {
        probe.setBlock(world, RESTARTED, "STONE")
        probe.storeBlockData(world, RESTARTED, "kept")

        scenario.stop()
        scenario.start()

        assertEquals("kept", probe.blockData(world, RESTARTED))
        assertEquals(listOf(RESTARTED_CHUNK_KEY), probe.chunkDataKeys(world, RESTARTED))
    }

    private companion object {

        /**
         * The first free layer above the flat world's grass.
         */
        const val GROUND = -60

        /**
         * Breaks the block it starts in, but nothing a few blocks away.
         */
        const val EXPLOSION_POWER = 1f

        /**
         * In chunk 2/2, eleven blocks from [UNTOUCHED].
         */
        val EXPLODED = BlockPosition(36, GROUND, 36)

        val UNTOUCHED = BlockPosition(44, GROUND, 44)

        /**
         * In chunk 4/4, which no other test touches.
         */
        val RESTARTED = BlockPosition(72, GROUND, 72)

        const val EXPLODED_CHUNK_KEY = "surf-paper-api:x4y-60z4"

        const val UNTOUCHED_CHUNK_KEY = "surf-paper-api:x12y-60z12"

        const val RESTARTED_CHUNK_KEY = "surf-paper-api:x8y-60z8"
    }
}
