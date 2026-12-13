package dev.slne.surf.api.minestom.npc

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component
import net.minestom.server.coordinate.Pos
import net.minestom.server.coordinate.Vec
import net.minestom.server.entity.EquipmentSlot
import net.minestom.server.instance.Instance
import net.minestom.server.item.ItemStack
import net.minestom.server.network.player.ResolvableProfile

/**
 * Creates the [MannequinNpc]s that [mannequinNpc] spawns.
 *
 * The NPC feature of the server implements this interface and installs itself with
 * [installProvider] while it is loaded.
 */
@InternalSurfApi
interface MannequinNpcFactory {

    /**
     * Creates an NPC from [settings], registers it and spawns it at [position] in [instance].
     */
    fun spawn(settings: MannequinNpcSettings, instance: Instance, position: Pos): MannequinNpc

    @InternalSurfApi
    companion object {

        @Volatile
        private var provider: MannequinNpcFactory? = null

        /**
         * The installed factory.
         *
         * @throws IllegalStateException if the NPC feature is not installed
         */
        val instance: MannequinNpcFactory
            get() = checkNotNull(provider) { "The NPC feature (withNpcLib) is not installed" }

        fun installProvider(provider: MannequinNpcFactory?) {
            this.provider = provider
        }
    }
}

/**
 * What a [MannequinNpcFactory] needs to create an NPC, as configured by [MannequinNpcBuilder].
 *
 * @property name the internal name of the NPC
 * @property hologram the hologram text shown above the NPC
 * @property hologramOffset where the hologram sits relative to the NPC's feet
 * @property profile the profile the mannequin renders, or `null` for the default profile
 * @property scale the size of the mannequin, where `1.0` is player-sized
 * @property description the text the client renders below the mannequin
 * @property equipment the items the NPC wears
 * @property interactHandlers the handlers that run when a player clicks the NPC
 */
@InternalSurfApi
class MannequinNpcSettings(
    val name: String,
    val hologram: Component,
    val hologramOffset: Vec,
    val profile: ResolvableProfile?,
    val scale: Double,
    val description: Component,
    val equipment: Map<EquipmentSlot, ItemStack>,
    val interactHandlers: List<(MannequinInteraction) -> Unit>,
)
