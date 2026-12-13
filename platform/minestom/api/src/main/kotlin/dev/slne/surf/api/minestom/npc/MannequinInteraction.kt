package dev.slne.surf.api.minestom.npc

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.entity.Player
import net.minestom.server.entity.PlayerHand

/**
 * A player clicking a [MannequinNpc], passed to the handlers of [MannequinNpcBuilder.onInteract].
 *
 * @property npc the clicked NPC
 * @property player the player who clicked
 * @property hand the hand the player used
 * @property type how the player clicked
 */
class MannequinInteraction @InternalSurfApi constructor(
    val npc: MannequinNpc,
    val player: Player,
    val hand: PlayerHand,
    val type: MannequinInteractionType,
)
