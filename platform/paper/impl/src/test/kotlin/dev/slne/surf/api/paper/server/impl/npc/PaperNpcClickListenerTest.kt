package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.npc.NpcInteractEvent
import dev.slne.surf.api.npc.NpcInteractionType
import dev.slne.surf.api.npc.impl.NpcClickGuard
import dev.slne.surf.api.npc.impl.NpcInteractions
import dev.slne.surf.api.npc.impl.NpcState
import io.mockk.every
import io.mockk.mockk
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent
import org.bukkit.block.Block
import org.bukkit.block.BlockFace
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.block.Action
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.util.Vector
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.*

class PaperNpcClickListenerTest {

    private val fake = FakeNpcServer()
    private val events = ArrayList<NpcInteractEvent>()
    private val eventBus = mockk<SurfEventBus>()
    private val clickGuard = NpcClickGuard()
    private val listener = PaperNpcClickListener(
        server = fake.server,
        platform = fake.platform,
        interactions = NpcInteractions(eventBus = eventBus, clickGuard = clickGuard),
        clickGuard = clickGuard,
    )
    private val player = fake.join()
    private var tick = 100

    init {
        every { fake.server.currentTick } answers { tick }
        every { eventBus.callSync(any()) } answers {
            val event = firstArg<NpcInteractEvent>()
            events.add(event)

            event
        }
        assertNotNull(fake.platform.spawn(fake.npc(), NpcState(fake.location)))
    }

    @AfterEach
    fun closeServer() {
        fake.close()
    }

    @Test
    fun `a right click is cancelled and fires one event for the main hand only`() {
        val mainHand = rightClick(player, EquipmentSlot.HAND)
        val offHand = rightClick(player, EquipmentSlot.OFF_HAND)

        assertTrue(mainHand.isCancelled)
        assertTrue(offHand.isCancelled)
        val event = events.single()
        assertEquals(NpcInteractionType.RIGHT_CLICK, event.type)
        assertEquals(player.uniqueId, event.playerUuid)
        assertSame(player, event.audience)
    }

    @Test
    fun `a left click is cancelled and fires one event`() {
        val attack = leftClick(player, fake.mannequin)

        assertTrue(attack.isCancelled)
        assertEquals(NpcInteractionType.LEFT_CLICK, events.single().type)
    }

    @Test
    fun `clicks on other entities are left alone`() {
        val other = mockk<Entity>(relaxed = true)

        assertFalse(leftClick(player, other).isCancelled)
        assertFalse(rightClick(player, EquipmentSlot.HAND, other).isCancelled)
        assertTrue(events.isEmpty())
    }

    @Test
    fun `the use of either hand after a right click is denied once`() {
        for (hand in listOf(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND)) {
            rightClick(player, hand)

            assertDenied(interaction(player, Action.RIGHT_CLICK_AIR, hand))
            assertUntouched(interaction(player, Action.RIGHT_CLICK_AIR, hand))
        }
    }

    @Test
    fun `the hit on the block behind an npc after a left click is denied`() {
        leftClick(player, fake.mannequin)
        tick += 2

        assertDenied(interaction(player, Action.LEFT_CLICK_BLOCK, EquipmentSlot.HAND))
    }

    @Test
    fun `the use of the block behind an npc after a right click is denied`() {
        rightClick(player, EquipmentSlot.HAND)

        assertDenied(interaction(player, Action.RIGHT_CLICK_BLOCK, EquipmentSlot.HAND))
    }

    @Test
    fun `an interaction of the other side or three ticks later passes`() {
        leftClick(player, fake.mannequin)
        assertUntouched(interaction(player, Action.RIGHT_CLICK_BLOCK, EquipmentSlot.HAND))
        tick += 3

        assertUntouched(interaction(player, Action.LEFT_CLICK_BLOCK, EquipmentSlot.HAND))
    }

    @Test
    fun `a physical interaction passes`() {
        rightClick(player, EquipmentSlot.HAND)

        assertUntouched(interaction(player, Action.PHYSICAL, hand = null))
    }

    @Test
    fun `a click of a player who is not a viewer is cancelled and has no other effect`() {
        fake.platform.bodyEntities[fake.mannequin.uniqueId] = fake.viewerNpc(emptySet())

        val rightClick = rightClick(player, EquipmentSlot.HAND)
        val leftClick = leftClick(player, fake.mannequin)

        assertTrue(rightClick.isCancelled)
        assertTrue(leftClick.isCancelled)
        assertTrue(events.isEmpty())
        assertUntouched(interaction(player, Action.RIGHT_CLICK_AIR, EquipmentSlot.HAND))
    }

    @Test
    fun `a quit drops the remembered clicks of the player`() {
        rightClick(player, EquipmentSlot.HAND)
        val quit = mockk<PlayerQuitEvent>()
        every { quit.player } returns player

        listener.onQuit(quit)

        assertUntouched(interaction(player, Action.RIGHT_CLICK_AIR, EquipmentSlot.HAND))
    }

    private fun rightClick(
        clicker: Player,
        hand: EquipmentSlot,
        entity: Entity = fake.mannequin,
    ): PlayerInteractAtEntityEvent {
        val event = PlayerInteractAtEntityEvent(clicker, entity, Vector(), hand)
        listener.onRightClick(event)

        return event
    }

    private fun leftClick(clicker: Player, entity: Entity): PrePlayerAttackEntityEvent {
        val event = PrePlayerAttackEntityEvent(clicker, entity, true)
        listener.onLeftClick(event)

        return event
    }

    private fun interaction(
        clicker: Player,
        action: Action,
        hand: EquipmentSlot?,
    ): PlayerInteractEvent {
        val isIntoAir = action == Action.LEFT_CLICK_AIR || action == Action.RIGHT_CLICK_AIR
        val clickedBlock = if (isIntoAir) null else mockk<Block>()
        val event = PlayerInteractEvent(clicker, action, null, clickedBlock, BlockFace.UP, hand)
        listener.onInteract(event)

        return event
    }

    private fun assertDenied(event: PlayerInteractEvent) {
        assertEquals(Event.Result.DENY, event.useItemInHand())
        assertEquals(Event.Result.DENY, event.useInteractedBlock())
    }

    private fun assertUntouched(event: PlayerInteractEvent) {
        assertEquals(Event.Result.DEFAULT, event.useItemInHand())

        if (event.clickedBlock != null) {
            assertEquals(Event.Result.ALLOW, event.useInteractedBlock())
        }
    }
}
