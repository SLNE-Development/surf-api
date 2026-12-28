package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.npc.impl.FakeNpcPlatform
import dev.slne.surf.api.npc.impl.OwnedNpcs
import dev.slne.surf.api.npc.impl.SPAWN
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

class NpcBodiesTest {

    private val platform = FakeNpcPlatform()
    private val bodies = NpcBodies(platform)
    private val npcs = OwnedNpcs(owner = "shop", bodies = bodies)

    @Test
    fun `a join flushes the bodies of the npcs that the player is a viewer of and of no other`() {
        val viewerUuid = UUID.randomUUID()
        platform.load(SPAWN)
        npcs.viewerNpc(name = "guide", location = SPAWN, viewers = setOf(viewerUuid))
        npcs.viewerNpc(name = "stranger", location = SPAWN, viewers = setOf(UUID.randomUUID()))
        npcs.globalNpc(name = "keeper", location = SPAWN)
        platform.runTasks()

        bodies.viewerJoined(viewerUuid)
        platform.runTasks()

        val flushed = platform.liveBodies.filter { it.changes.isNotEmpty() }
        assertEquals(listOf("guide"), flushed.map { it.npc.name })
    }
}
