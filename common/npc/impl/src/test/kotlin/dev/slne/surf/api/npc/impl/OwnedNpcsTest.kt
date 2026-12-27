package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.Npc
import dev.slne.surf.api.npc.NpcBuilder
import dev.slne.surf.api.npc.ViewerNpc
import dev.slne.surf.api.npc.impl.body.NpcBodies
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.concurrent.thread
import kotlin.test.*

class OwnedNpcsTest {

    private val platform = FakeNpcPlatform()
    private val bodies = NpcBodies(platform)
    private val npcs = OwnedNpcs(owner = "shop", bodies = bodies)

    @Test
    fun `an npc is found by its name`() {
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN)
        val guide = npcs.viewerNpc(name = "guide", location = SPAWN)

        assertSame(keeper, npcs["keeper"])
        assertSame(guide, npcs["guide"])
        assertNull(npcs["nobody"])
        assertEquals(setOf(keeper, guide), npcs.all.toSet())
        assertFalse(npcs["keeper"] is ViewerNpc)
    }

    @Test
    fun `a taken name throws`() {
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN)

        assertFailsWith<IllegalArgumentException> {
            npcs.viewerNpc(name = "keeper", location = SPAWN)
        }

        assertSame(keeper, npcs["keeper"])
    }

    @Test
    fun `two owners may use one name`() {
        val others = OwnedNpcs(owner = "quest", bodies = bodies)

        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN)
        val other = others.globalNpc(name = "keeper", location = SPAWN)

        assertSame(keeper, npcs["keeper"])
        assertSame(other, others["keeper"])
    }

    @Test
    fun `a deleted name is free at once`() {
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN)
        keeper.delete()

        assertNull(npcs["keeper"])
        assertTrue(npcs.all.isEmpty())

        val successor = npcs.globalNpc(name = "keeper", location = SPAWN)
        keeper.delete()

        assertSame(successor, npcs["keeper"])
    }

    @Test
    fun `a deleted npc is gone before its release`() {
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN) as ManagedNpc
        keeper.replaceState { it.copy(isDeleted = true) }

        assertNull(npcs["keeper"])
        assertTrue(npcs.all.isEmpty())

        val successor = npcs.globalNpc(name = "keeper", location = SPAWN)
        npcs.release(keeper)

        assertSame(successor, npcs["keeper"])
    }

    @Test
    fun `a block that throws creates no npc`() {
        assertFailsWith<IllegalStateException> {
            npcs.globalNpc(name = "keeper", location = SPAWN) { error("boom") }
        }

        assertNull(npcs["keeper"])
    }

    @Test
    fun `a builder takes no changes after creation`() {
        lateinit var builder: NpcBuilder
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN) { builder = this }

        assertFailsWith<IllegalStateException> { builder.scale = 2.0 }
        assertFailsWith<IllegalStateException> { builder.nameTag = null }
        assertFailsWith<IllegalStateException> {
            builder.platformEquipment.helmet = FakeItem("cap")
        }
        assertFailsWith<IllegalStateException> { builder.onInteract {} }
        assertEquals(1.0, keeper.scale)
        assertNull(keeper.platformEquipment.helmet)
    }

    @Test
    fun `an npc keeps the click handlers of its builder`() {
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN) {
            onInteract {}
            onInteract {}
        }

        assertEquals(2, (keeper as ManagedNpc).interactHandlers.size)
    }

    @Test
    fun `a server without npc support throws before the block runs`() {
        platform.isAvailable = false
        var hasRun = false

        assertFailsWith<IllegalStateException> {
            npcs.globalNpc(name = "keeper", location = SPAWN) { hasRun = true }
        }

        assertFalse(hasRun)
        assertNull(npcs["keeper"])
    }

    @Test
    fun `all npcs can be deleted at once`() {
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN)
        val guide = npcs.viewerNpc(name = "guide", location = SPAWN)

        npcs.deleteAll()

        assertTrue(keeper.isDeleted)
        assertTrue(guide.isDeleted)
        assertTrue(npcs.all.isEmpty())
    }

    @Test
    fun `one of many threads gets a name`() {
        val winners = ConcurrentLinkedQueue<Npc>()

        val creators = List(8) {
            thread {
                val playerUuid = UUID.randomUUID()

                try {
                    winners.add(
                        npcs.viewerNpc(
                            name = "guide",
                            location = SPAWN,
                            viewers = setOf(playerUuid),
                        ),
                    )
                } catch (_: IllegalArgumentException) {
                    return@thread
                }
            }
        }

        for (creator in creators) {
            creator.join()
        }

        assertSame(winners.single(), npcs["guide"])
    }
}
