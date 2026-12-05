package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.Duration

/**
 * FR-0054: `Block.pdc()` keeps the only reference to its `CraftChunk` in a `WeakReference`, so a
 * container that is held while a garbage collection runs throws on its next write.
 *
 * The probe takes a container, forces garbage collections until a weak canary object is cleared,
 * and writes through the held container. A second test pins the sibling defect of the same
 * cluster: two containers of one block overwrite each other's writes. The remaining tests cover
 * the live view: `readFromBytes`, copying between block containers, and pistons moving a chain of
 * blocks with data. Pistons move only in chunks a player keeps ticking, so that test builds its
 * chain in a connected bot's chunk.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0054ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0054")
        probe.setBlock(WORLD, BLOCK, "STONE")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a block container held across a garbage collection still writes to its block`() {
        val reply = probe.request(
            "fr0054-held-container",
            WORLD,
            BLOCK.x,
            BLOCK.y,
            BLOCK.z,
        )

        assertEquals("stored", reply, "The write through the held container")
    }

    @Test
    fun `two containers of one block keep each other's writes`() {
        val reply = probe.request(
            "fr0054-two-containers",
            WORLD,
            BLOCK.x,
            BLOCK.y,
            BLOCK.z,
        )

        assertEquals("first=true second=true", reply, "The keys the block holds after both writes")
    }

    @Test
    fun `data read from bytes is visible through a fresh container`() {
        val reply = probe.request(
            "fr0054-read-from-bytes",
            WORLD,
            BLOCK.x,
            BLOCK.y,
            BLOCK.z,
        )

        assertEquals("from-bytes", reply, "The value a fresh container reads")
    }

    @Test
    fun `copying into another block's container merges into that block's data`() {
        val reply = probe.request(
            "fr0054-copy-between-containers",
            WORLD,
            BLOCK.x,
            BLOCK.y,
            BLOCK.z,
        )

        assertEquals("copied=copied kept=kept", reply, "The data the target block holds")
    }

    @Test
    fun `pistons move the data of a block chain and leave the vacated position empty`() {
        scenario.connect(PISTON_PLAYER)
        val feet = probe.position(PISTON_PLAYER)
        val piston = BlockPosition(
            feet.chunkX * CHUNK_SIZE + 4,
            feet.y,
            feet.chunkZ * CHUNK_SIZE + 4,
        )
        val front = piston.copy(x = piston.x + 1)
        val back = piston.copy(x = piston.x + 2)
        val beyond = piston.copy(x = piston.x + 3)
        val power = piston.copy(z = piston.z + 1)

        for (cleared in listOf(beyond, beyond.copy(x = beyond.x + 1), power)) {
            probe.setBlock(WORLD, cleared, "AIR")
        }
        probe.request("fr0054-sticky-piston", WORLD, piston.x, piston.y, piston.z)
        probe.setBlock(WORLD, front, "STONE")
        probe.setBlock(WORLD, back, "STONE")
        probe.storeBlockData(WORLD, front, "front")
        probe.storeBlockData(WORLD, back, "back")

        probe.setBlock(WORLD, power, "REDSTONE_BLOCK")
        awaitUntil("the piston to push the chain") { probe.blockType(WORLD, beyond) == "STONE" }

        assertNull(probe.blockData(WORLD, front), "The data at the piston head")
        assertEquals("front", probe.blockData(WORLD, back), "The data one block further")
        assertEquals("back", probe.blockData(WORLD, beyond), "The data two blocks further")

        probe.setBlock(WORLD, power, "AIR")
        awaitUntil("the sticky piston to pull back the front block") {
            probe.blockType(WORLD, back) == "AIR"
        }

        assertEquals("front", probe.blockData(WORLD, front), "The data of the pulled block")
        assertNull(probe.blockData(WORLD, back), "The data at the vacated position")
        assertEquals("back", probe.blockData(WORLD, beyond), "The data of the block left behind")
    }

    private fun awaitUntil(description: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + AWAIT_TIMEOUT.toNanos()

        while (!condition()) {
            if (System.nanoTime() > deadline) fail<Unit>("Timed out waiting for $description")

            Thread.sleep(POLL.toMillis())
        }
    }

    private companion object {

        const val WORLD = "world"

        val BLOCK = BlockPosition(4, 64, 4)

        const val PISTON_PLAYER = "PistonChain"

        const val CHUNK_SIZE = 16

        val AWAIT_TIMEOUT: Duration = Duration.ofSeconds(10)

        val POLL: Duration = Duration.ofMillis(100)
    }
}
