package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcInteractionType
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import org.springframework.stereotype.Component
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * A hand of a player.
 */
@InternalSurfApi
enum class NpcHand {
    MAIN_HAND,
    OFF_HAND,
}

/**
 * One hand of a player and the side it acts on, as a click on an NPC or a following interaction
 * reports them.
 */
@InternalSurfApi
data class NpcClick(
    val playerUuid: UUID,
    val hand: NpcHand,
    val type: NpcInteractionType,
)

/**
 * Remembers the clicks on NPCs, so that the platform can cancel the interaction that the client
 * sends after each.
 *
 * A right click on a mannequin also uses the held item, and the swing of a left click also hits the
 * air or the block behind. No packet says that such an interaction belongs to a click, so the next
 * one of the same hand and side within [WINDOW_TICKS] ticks counts as part of it.
 *
 * A server has one instance. Thread-safe; the calls for one player come from the thread that owns
 * the player.
 */
@InternalSurfApi
@Component
class NpcClickGuard {

    private val clickTicks = ConcurrentHashMap<NpcClick, Long>()

    /**
     * @param tick the server tick of the click
     */
    fun remember(click: NpcClick, tick: Long) {
        clickTicks[click] = tick
    }

    /**
     * Whether [interaction] belongs to a click and has to be cancelled. A click catches one
     * interaction.
     *
     * @param tick the server tick of the interaction, counted like that of [remember]
     */
    fun catches(interaction: NpcClick, tick: Long): Boolean {
        val clickTick = clickTicks.remove(interaction) ?: return false

        return tick - clickTick in 0..WINDOW_TICKS
    }

    /**
     * Drops what is remembered about the player, who left the server.
     */
    fun forget(playerUuid: UUID) {
        for (hand in NpcHand.entries) {
            for (type in NpcInteractionType.entries) {
                clickTicks.remove(NpcClick(playerUuid, hand, type))
            }
        }
    }

    private companion object {
        const val WINDOW_TICKS = 2
    }
}
