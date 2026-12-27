package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.npc.NpcBuilder
import dev.slne.surf.api.npc.NpcInteractEvent
import dev.slne.surf.api.npc.NpcInteractionType
import dev.slne.surf.api.npc.impl.body.NpcBodies
import io.mockk.every
import io.mockk.mockk
import net.kyori.adventure.audience.Audience
import java.util.*
import kotlin.test.*

class NpcInteractionsTest {

    private val journal = ArrayList<String>()
    private val events = ArrayList<NpcInteractEvent>()
    private val eventBus = mockk<SurfEventBus> {
        every { callSync(any()) } answers {
            journal.add("bus")
            events.add(firstArg())

            firstArg()
        }
    }
    private val guard = NpcClickGuard()
    private val interactions = NpcInteractions(eventBus = eventBus, clickGuard = guard)
    private val npcs = OwnedNpcs(owner = "shop", bodies = NpcBodies(FakeNpcPlatform()))
    private val audience = Audience.empty()
    private val playerUuid = UUID.randomUUID()
    private val click = NpcClick(playerUuid, NpcHand.MAIN_HAND, NpcInteractionType.RIGHT_CLICK)

    @Test
    fun `the handlers run in their order and before the bus listeners`() {
        val keeper = keeper {
            onInteract { journal.add("first") }
            onInteract { journal.add("second") }
        }

        interactions.click(keeper, click, audience, tick = 1)

        assertEquals(listOf("first", "second", "bus"), journal)
        val event = events.single()
        assertSame(keeper, event.npc)
        assertEquals(playerUuid, event.playerUuid)
        assertSame(audience, event.audience)
        assertEquals(NpcInteractionType.RIGHT_CLICK, event.type)
    }

    @Test
    fun `a failing handler is logged and stops neither the next one nor the bus`() {
        val keeper = keeper {
            onInteract { throw AssertionError("boom") }
            onInteract { journal.add("second") }
        }

        val warnings = CapturedLog.warningsDuring {
            interactions.click(keeper, click, audience, tick = 1)
        }

        assertEquals(listOf("second", "bus"), journal)
        assertContains(warnings.single(), "keeper")
        assertContains(warnings.single(), "shop")
    }

    @Test
    fun `a click of a player who is not a viewer is dropped and not guarded`() {
        val guide = npcs.viewerNpc(name = "guide", location = SPAWN) {
            onInteract { journal.add("handler") }
        }

        interactions.click(guide as ManagedNpc, click, audience, tick = 1)

        assertTrue(journal.isEmpty())
        assertFalse(guard.catches(click, tick = 1))
    }

    @Test
    fun `a click of a viewer is dispatched until the viewer is removed`() {
        val guide = npcs.viewerNpc(name = "guide", location = SPAWN, viewers = setOf(playerUuid))

        interactions.click(guide as ManagedNpc, click, audience, tick = 1)
        onAnotherThread { guide.removeViewer(playerUuid) }
        interactions.click(guide, click, audience, tick = 5)

        assertEquals(listOf("bus"), journal)
        assertFalse(guard.catches(click, tick = 5))
    }

    @Test
    fun `a click on a deleted npc is dropped but guarded`() {
        val keeper = keeper { onInteract { journal.add("handler") } }
        keeper.delete()

        interactions.click(keeper, click, audience, tick = 1)

        assertTrue(journal.isEmpty())
        assertTrue(guard.catches(click, tick = 1))
    }

    @Test
    fun `an off hand click is guarded without an event`() {
        val keeper = keeper { onInteract { journal.add("handler") } }
        val offHandClick = click.copy(hand = NpcHand.OFF_HAND)

        interactions.click(keeper, offHandClick, audience, tick = 1)

        assertTrue(journal.isEmpty())
        assertTrue(guard.catches(offHandClick, tick = 1))
    }

    @Test
    fun `a click that is being dispatched is finished when its npc is deleted meanwhile`() {
        val keeper = keeper {
            onInteract { event -> event.npc.delete() }
            onInteract { journal.add("second") }
        }

        interactions.click(keeper, click, audience, tick = 1)

        assertTrue(keeper.isDeleted)
        assertEquals(listOf("second", "bus"), journal)
    }

    private fun keeper(configure: NpcBuilder.() -> Unit): ManagedNpc {
        val keeper = npcs.globalNpc(name = "keeper", location = SPAWN, configure = configure)

        return keeper as ManagedNpc
    }
}
