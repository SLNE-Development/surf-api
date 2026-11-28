package dev.slne.surf.api.paper.scenario.test

import org.geysermc.mcprotocollib.protocol.data.game.entity.type.EntityType
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * Checks surf-api's multi-location visualizer from the viewer's side: a point's block display
 * spawns once its chunk reaches the viewer, once only, and despawns when the point is removed or
 * its chunk leaves the viewer.
 *
 * Packets reach the bot in the order the server sent them, so after the bot received a removal
 * that the test triggered, every spawn the server sent before it has arrived as well.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class VisualizerScenarioTest {

    private lateinit var scenario: ScenarioServer

    private val probe get() = scenario.probe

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
    fun `a viewer is sent each point once its chunk arrives and loses it with the chunk`() {
        val bot = scenario.connect("Watcher")
        val feet = probe.position("Watcher")
        val near = chunkCentre(feet.chunkX, feet.chunkZ, feet.y)
        val nearNeighbour = near.copy(x = near.x + 1)
        val far = chunkCentre(feet.chunkX + FAR_CHUNK_DISTANCE, feet.chunkZ, feet.y)

        val visualizer = probe.visualize("Watcher", listOf(near, nearNeighbour, far))

        val nearSpawn = bot.awaitBlockDisplayAt(near)
        val neighbourSpawn = bot.awaitBlockDisplayAt(nearNeighbour)

        probe.removeVisualPoint(visualizer, nearNeighbour)

        bot.awaitEntityRemoved(neighbourSpawn.entityId)
        assertEquals(listOf(near, nearNeighbour), bot.blockDisplayPositions())

        probe.teleport("Watcher", far)

        val farSpawn = bot.awaitBlockDisplayAt(far)
        bot.awaitEntityRemoved(nearSpawn.entityId)

        probe.removeVisualPoint(visualizer, far)

        bot.awaitEntityRemoved(farSpawn.entityId)
        assertEquals(listOf(near, nearNeighbour, far), bot.blockDisplayPositions())
    }

    private fun Bot.awaitBlockDisplayAt(position: BlockPosition): EntitySpawn {
        return awaitEntitySpawn(EntityType.BLOCK_DISPLAY, "a block display at $position") { spawn ->
            spawn.blockPosition == position
        }
    }

    /**
     * The positions of every block display spawned for the bot so far, west to east, with a
     * position as often as it was spawned.
     */
    private fun Bot.blockDisplayPositions(): List<BlockPosition> {
        return entitySpawns(EntityType.BLOCK_DISPLAY)
            .map(EntitySpawn::blockPosition)
            .sortedBy(BlockPosition::x)
    }

    private fun chunkCentre(chunkX: Int, chunkZ: Int, y: Int): BlockPosition {
        return BlockPosition(
            chunkX * CHUNK_SIZE + CHUNK_SIZE / 2,
            y,
            chunkZ * CHUNK_SIZE + CHUNK_SIZE / 2,
        )
    }

    private companion object {

        const val CHUNK_SIZE = 16

        /**
         * Far beyond any view distance, so the bot has not received the chunk before it
         * teleports there, and loses the chunk it started in when it does.
         */
        const val FAR_CHUNK_DISTANCE = 64
    }
}
