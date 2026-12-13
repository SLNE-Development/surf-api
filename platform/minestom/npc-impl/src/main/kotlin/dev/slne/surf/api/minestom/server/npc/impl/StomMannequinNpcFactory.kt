package dev.slne.surf.api.minestom.server.npc.impl

import codes.bed.minestom.npc.api.NpcInteractionType
import dev.slne.surf.api.minestom.npc.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.instance.Instance

/**
 * Creates [StomMannequinNpc]s and registers them with StomNPCs.
 */
internal object StomMannequinNpcFactory : MannequinNpcFactory {

    override fun spawn(
        settings: MannequinNpcSettings,
        instance: Instance,
        position: Pos,
    ): MannequinNpc {
        val npc = StomMannequinNpc(settings)

        for (handler in settings.interactHandlers) {
            npc.onInteract { interaction ->
                handler(
                    MannequinInteraction(
                        npc = npc,
                        player = interaction.player,
                        hand = interaction.hand,
                        type = interaction.type.toMannequinInteractionType(),
                    ),
                )
            }
        }

        npc.spawn()
        npc.setInstance(instance, position)

        return npc
    }

    private fun NpcInteractionType.toMannequinInteractionType(): MannequinInteractionType {
        return when (this) {
            NpcInteractionType.RIGHT_CLICK -> MannequinInteractionType.RIGHT_CLICK
            NpcInteractionType.LEFT_CLICK -> MannequinInteractionType.LEFT_CLICK
        }
    }
}
