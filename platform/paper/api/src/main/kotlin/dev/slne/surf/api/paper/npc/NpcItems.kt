package dev.slne.surf.api.paper.npc

import dev.slne.surf.api.npc.NpcEquipment
import dev.slne.surf.api.npc.NpcSettings
import org.bukkit.inventory.ItemStack

/**
 * The items the NPC holds and wears.
 */
@Suppress("UNCHECKED_CAST")
val NpcSettings.equipment: NpcEquipment<ItemStack>
    get() = platformEquipment as NpcEquipment<ItemStack>
