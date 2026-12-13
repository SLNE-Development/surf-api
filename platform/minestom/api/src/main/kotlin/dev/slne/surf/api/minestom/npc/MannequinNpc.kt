package dev.slne.surf.api.minestom.npc

import net.kyori.adventure.text.Component
import net.minestom.server.entity.Entity
import net.minestom.server.entity.EquipmentSlot
import net.minestom.server.item.ItemStack
import org.jetbrains.annotations.ApiStatus
import java.util.*

/**
 * A mannequin NPC spawned by [mannequinNpc].
 *
 * Only surf-api implements this interface. The NPC feature of the server (`withNpcLib()`) must be
 * installed to spawn one.
 */
@ApiStatus.NonExtendable
interface MannequinNpc {

    /**
     * The identity of the NPC, equal to the uuid of its [entity].
     */
    val id: UUID

    /**
     * The mannequin entity in the NPC's instance. Teleport or otherwise move the NPC through it.
     */
    val entity: Entity

    /**
     * Replaces the hologram text shown above the NPC.
     */
    fun updateHologram(hologram: Component)

    /**
     * Returns the item the NPC wears in [slot], or [ItemStack.AIR] when the slot is empty.
     */
    fun getEquipment(slot: EquipmentSlot): ItemStack

    /**
     * Equips [item] in [slot] and sends the change to the players who see the NPC.
     */
    fun setEquipment(slot: EquipmentSlot, item: ItemStack)

    /**
     * Removes the NPC, its entity and its hologram from the instance.
     */
    fun remove()
}
