package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcInteractionType
import java.util.*
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NpcClickGuardTest {

    private val guard = NpcClickGuard()
    private val playerUuid = UUID.randomUUID()
    private val rightClick = NpcClick(playerUuid, NpcHand.MAIN_HAND, NpcInteractionType.RIGHT_CLICK)

    @Test
    fun `one interaction of the clicking hand is caught`() {
        guard.remember(rightClick, tick = 10)

        assertTrue(guard.catches(rightClick, tick = 10))
        assertFalse(guard.catches(rightClick, tick = 10))
    }

    @Test
    fun `every hand is guarded on its own`() {
        val offHandClick = rightClick.copy(hand = NpcHand.OFF_HAND)
        guard.remember(rightClick, tick = 10)
        guard.remember(offHandClick, tick = 10)

        assertTrue(guard.catches(rightClick, tick = 10))
        assertTrue(guard.catches(offHandClick, tick = 10))
        assertFalse(guard.catches(rightClick, tick = 10))
        assertFalse(guard.catches(offHandClick, tick = 10))
    }

    @Test
    fun `an interaction of another side or player is not caught and leaves the click`() {
        guard.remember(rightClick, tick = 10)

        val leftClick = rightClick.copy(type = NpcInteractionType.LEFT_CLICK)
        val otherPlayer = rightClick.copy(playerUuid = UUID.randomUUID())

        assertFalse(guard.catches(leftClick, tick = 10))
        assertFalse(guard.catches(otherPlayer, tick = 10))
        assertTrue(guard.catches(rightClick, tick = 10))
    }

    @Test
    fun `an interaction is caught up to 2 ticks after its click`() {
        guard.remember(rightClick, tick = 10)
        assertTrue(guard.catches(rightClick, tick = 12))

        guard.remember(rightClick, tick = 20)
        assertFalse(guard.catches(rightClick, tick = 23))
    }

    @Test
    fun `the next click is caught again`() {
        guard.remember(rightClick, tick = 10)
        assertTrue(guard.catches(rightClick, tick = 11))

        guard.remember(rightClick, tick = 14)

        assertTrue(guard.catches(rightClick, tick = 15))
    }

    @Test
    fun `forgetting a player drops the clicks of that player only`() {
        val offHandClick = rightClick.copy(hand = NpcHand.OFF_HAND)
        val otherPlayer = rightClick.copy(playerUuid = UUID.randomUUID())
        guard.remember(rightClick, tick = 10)
        guard.remember(offHandClick, tick = 10)
        guard.remember(otherPlayer, tick = 10)

        guard.forget(playerUuid)

        assertFalse(guard.catches(rightClick, tick = 10))
        assertFalse(guard.catches(offHandClick, tick = 10))
        assertTrue(guard.catches(otherPlayer, tick = 10))
    }
}
