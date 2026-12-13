package dev.slne.surf.api.minestom.npc

import net.kyori.adventure.text.Component
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.EquipmentSlot
import net.minestom.server.instance.Instance
import net.minestom.server.item.ItemStack
import net.minestom.server.network.player.ResolvableProfile
import java.util.*

/**
 * Builds and spawns a [MannequinNpc].
 *
 * ```
 * val npc = mannequinNpc("shop", instance, Pos(0.5, 100.0, 0.5)) {
 *     hologram = Component.text("Shop")
 *     profile = ResolvableProfile(PlayerSkin(textures, signature))
 *     scale = 1.5
 *     onInteract { interaction -> interaction.player.sendMessage("Hello!") }
 * }
 * ```
 */
class MannequinNpcBuilder(private val name: String) {

    /**
     * The hologram text shown above the NPC.
     */
    var hologram: Component = Component.empty()

    /**
     * The profile the mannequin renders, or `null` for the default profile.
     */
    var profile: ResolvableProfile? = null

    /**
     * The size of the mannequin, where `1.0` is player-sized.
     */
    var scale: Double = 1.0

    /**
     * Where the hologram sits relative to the NPC's feet. Defaults to just above the
     * mannequin's head, following [scale].
     */
    var hologramOffset: Vec? = null

    /**
     * The text the client renders below the mannequin. Empty hides the client's default
     * mannequin label.
     */
    var description: Component = Component.empty()

    private val interactHandlers = ArrayList<(MannequinInteraction) -> Unit>()

    private val equipments = EnumMap<EquipmentSlot, ItemStack>(EquipmentSlot::class.java)

    /**
     * Runs [handler] whenever a player clicks the NPC.
     */
    fun onInteract(handler: (MannequinInteraction) -> Unit) {
        interactHandlers += handler
    }

    /**
     * Equips [item] in [slot] of the NPC.
     */
    fun setEquipment(slot: EquipmentSlot, item: ItemStack) {
        equipments[slot] = item
    }

    internal fun spawn(instance: Instance, position: Pos): MannequinNpc {
        val settings = MannequinNpcSettings(
            name = name,
            hologram = hologram,
            hologramOffset = hologramOffset ?: Vec(0.0, HOLOGRAM_HEIGHT * scale, 0.0),
            profile = profile,
            scale = scale,
            description = description,
            equipment = equipments,
            interactHandlers = interactHandlers,
        )

        return MannequinNpcFactory.instance.spawn(settings, instance, position)
    }

    private companion object {
        const val HOLOGRAM_HEIGHT = 2.1
    }
}

/**
 * Creates a [MannequinNpc] named [name], configures it with [block] and spawns it at
 * [position] in [instance].
 *
 * @throws IllegalStateException if the NPC feature is not installed
 */
fun mannequinNpc(
    name: String,
    instance: Instance,
    position: Pos,
    block: MannequinNpcBuilder.() -> Unit,
): MannequinNpc {
    val builder = MannequinNpcBuilder(name)
    builder.block()

    return builder.spawn(instance, position)
}
