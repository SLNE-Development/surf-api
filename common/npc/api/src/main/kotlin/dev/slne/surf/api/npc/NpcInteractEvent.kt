package dev.slne.surf.api.npc

import dev.slne.surf.api.event.SurfSyncEvent
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience
import java.util.*

/**
 * Fired when a player clicks an NPC, on the thread that owns the player.
 *
 * The handlers added with [NpcBuilder.onInteract] run first, then the listeners on the surf event
 * bus. The event cannot be cancelled: surf-api always suppresses the vanilla action and the use of
 * the held item. A player who holds the right mouse button clicks about five times per second.
 *
 * A click on a deleted NPC, or on a [ViewerNpc] by a player who is not a viewer, fires nothing.
 *
 * @property audience the player, to answer without a platform type
 * @property type the mouse button
 */
class NpcInteractEvent @InternalSurfApi constructor(
    val npc: Npc,
    val playerUuid: UUID,
    val audience: Audience,
    val type: NpcInteractionType,
) : SurfSyncEvent()
