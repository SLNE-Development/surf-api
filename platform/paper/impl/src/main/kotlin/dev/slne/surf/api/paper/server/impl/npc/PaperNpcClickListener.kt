package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.npc.NpcInteractionType
import dev.slne.surf.api.npc.impl.*
import dev.slne.surf.api.paper.event.BukkitListener
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent
import org.bukkit.Server
import org.bukkit.entity.Player
import org.bukkit.event.Event
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.inventory.EquipmentSlot

/**
 * Reports the clicks on the bodies of NPCs and denies the use of the held item that the client
 * sends after each.
 *
 * Every click on a body is cancelled, also one that fires no event. The interaction that follows
 * cannot be hidden: other plugins still get its [PlayerInteractEvent], with the use of the block
 * and of the item denied, so a tool that reacts to a click into the air has to check
 * [PlayerInteractEvent.useItemInHand].
 *
 * The server fires the click events on the thread of the player, and only if it owns the NPC too.
 */
@BukkitListener
internal class PaperNpcClickListener(
    private val server: Server,
    private val platform: PaperNpcPlatform,
    private val interactions: NpcInteractions,
    private val clickGuard: NpcClickGuard,
) : Listener {

    private val currentTick: Long
        get() = server.currentTick.toLong()

    @EventHandler(priority = EventPriority.LOWEST)
    fun onRightClick(event: PlayerInteractAtEntityEvent) {
        val npc = platform.bodyEntities[event.rightClicked.uniqueId] ?: return
        event.isCancelled = true

        click(npc, event.player, event.hand.toNpcHand(), NpcInteractionType.RIGHT_CLICK)
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onLeftClick(event: PrePlayerAttackEntityEvent) {
        val npc = platform.bodyEntities[event.attacked.uniqueId] ?: return
        event.isCancelled = true

        click(npc, event.player, NpcHand.MAIN_HAND, NpcInteractionType.LEFT_CLICK)
    }

    /**
     * Receives cancelled events as well, because a click into the air starts as cancelled.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    fun onInteract(event: PlayerInteractEvent) {
        val hand = event.hand ?: return
        val type = if (event.action.isLeftClick) {
            NpcInteractionType.LEFT_CLICK
        } else {
            NpcInteractionType.RIGHT_CLICK
        }

        val interaction = NpcClick(
            playerUuid = event.player.uniqueId,
            hand = hand.toNpcHand(),
            type = type,
        )

        if (clickGuard.catches(interaction, currentTick)) {
            event.setUseInteractedBlock(Event.Result.DENY)
            event.setUseItemInHand(Event.Result.DENY)
        }
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        clickGuard.forget(event.player.uniqueId)
    }

    private fun click(npc: ManagedNpc, player: Player, hand: NpcHand, type: NpcInteractionType) {
        val click = NpcClick(playerUuid = player.uniqueId, hand = hand, type = type)

        interactions.click(npc = npc, click = click, audience = player, tick = currentTick)
    }

    private fun EquipmentSlot.toNpcHand(): NpcHand {
        return if (this == EquipmentSlot.OFF_HAND) NpcHand.OFF_HAND else NpcHand.MAIN_HAND
    }
}
