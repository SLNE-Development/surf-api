package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.npc.impl.FakeNpcPlatform
import dev.slne.surf.api.npc.impl.OwnedNpcs
import dev.slne.surf.api.npc.impl.SPAWN
import net.kyori.adventure.key.Key
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * No chunk is loaded here, so no NPC gets a body, and the tasks that a chunk load queues show
 * which NPCs the load looked at.
 */
class NpcChunkIndexTest {

    private val platform = FakeNpcPlatform()
    private val bodies = NpcBodies(platform)
    private val npcs = OwnedNpcs(owner = "shop", bodies = bodies)

    @Test
    fun `a chunk event looks at the npcs of that chunk only`() {
        npcs.globalNpc(name = "keeper", location = SPAWN)
        npcs.globalNpc(name = "neighbour", location = SPAWN.copy(x = 15.9))
        npcs.globalNpc(name = "far", location = SPAWN.copy(x = 16.0))
        npcs.globalNpc(name = "elsewhere", location = SPAWN.copy(worldKey = OTHER_WORLD))
        platform.runTasks()

        assertEquals(2, tasksOfChunkLoad(chunkX = 0, chunkZ = 0))
        assertEquals(1, tasksOfChunkLoad(chunkX = 1, chunkZ = 0))
        assertEquals(0, tasksOfChunkLoad(chunkX = 0, chunkZ = 1))
        assertEquals(1, tasksOfChunkLoad(chunkX = 0, chunkZ = 0, worldKey = OTHER_WORLD))
    }

    @Test
    fun `a negative coordinate belongs to the chunk below zero`() {
        npcs.globalNpc(name = "keeper", location = SPAWN.copy(x = -0.5, z = -16.5))
        platform.runTasks()

        assertEquals(1, tasksOfChunkLoad(chunkX = -1, chunkZ = -2))
        assertEquals(0, tasksOfChunkLoad(chunkX = 0, chunkZ = -1))
    }

    @Test
    fun `the index follows a teleport and forgets a deleted npc`() {
        val npc = npcs.globalNpc(name = "keeper", location = SPAWN)

        npc.teleport(SPAWN.copy(x = 160.5))
        platform.runTasks()

        assertEquals(0, tasksOfChunkLoad(chunkX = 0, chunkZ = 0))
        assertEquals(1, tasksOfChunkLoad(chunkX = 10, chunkZ = 0))

        npc.delete()
        platform.runTasks()

        assertEquals(0, tasksOfChunkLoad(chunkX = 10, chunkZ = 0))
    }

    @Test
    fun `concurrent teleports leave the npc in the chunk of its location only`() {
        val npc = npcs.globalNpc(name = "keeper", location = SPAWN)
        val locations = List(3) { SPAWN.copy(x = it * 16 + 0.5) }

        repeat(50) { round ->
            val movers = List(4) { mover ->
                thread {
                    val random = Random(round * 4 + mover)

                    repeat(50) { npc.teleport(locations[random.nextInt(locations.size)]) }
                }
            }
            for (mover in movers) {
                mover.join()
            }
            platform.runTasks()

            for (chunkX in locations.indices) {
                val expected = if (chunkX == chunkXOf(npc.location)) 1 else 0

                assertEquals(expected, tasksOfChunkLoad(chunkX, chunkZ = 0), "round $round")
            }
        }
    }

    private fun tasksOfChunkLoad(chunkX: Int, chunkZ: Int, worldKey: Key = SPAWN.worldKey): Int {
        bodies.chunkLoaded(worldKey, chunkX, chunkZ)
        val tasks = platform.pendingTasks
        platform.runTasks()

        return tasks
    }

    private fun chunkXOf(location: NpcLocation): Int = (location.x / 16).toInt()

    private companion object {
        val OTHER_WORLD = Key.key("the_nether")
    }
}
