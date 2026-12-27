package dev.slne.surf.api.paper.npc

import dev.slne.surf.api.npc.NpcInteractEvent
import org.bukkit.entity.Player

/**
 * The player who clicked.
 */
val NpcInteractEvent.player: Player
    get() = audience as Player
