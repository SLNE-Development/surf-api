@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPlayerBridge.PlayerInventoryEdit
import dev.slne.surf.api.paper.nms.common.dummy.DummyEntityEquipment
import org.bukkit.inventory.EntityEquipment
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack

/**
 * One edit of the inventory stored in an offline player's data file.
 *
 * The main hand of [edit]'s equipment is the item of [heldSlot], as for an online player; the
 * other equipment slots go to [storedEquipment]. [editedStorage] holds the storage slots to save,
 * and the saved equipment must not contain a main hand item, because the server takes the main
 * hand from the held storage slot when it loads the player.
 *
 * @param storedItems the 36 storage slots of the file, an empty stack for an empty slot
 * @param heldSlot the selected hotbar slot of the file
 * @param storedEquipment the armor and off hand of the file, changed by [edit]
 */
class StoredInventoryEdit(
    storedItems: List<ItemStack>,
    private val heldSlot: Int,
    val storedEquipment: EntityEquipment,
) {

    private val storageSlots = StorageSlotsEdit(storedItems)
    private val equipment = HeldSlotEquipment(storedEquipment, storedItems[heldSlot].clone())

    val edit = PlayerInventoryEdit(storageSlots.items, equipment)

    /**
     * Returns the 36 storage slots after [edit].
     */
    fun editedStorage(): List<ItemStack> {
        return storageSlots.editedStorage(heldSlot, equipment.mainHand)
    }

    private class HeldSlotEquipment(
        private val storedEquipment: EntityEquipment,
        var mainHand: ItemStack,
    ) : DummyEntityEquipment() {

        override fun setItem(slot: EquipmentSlot, item: ItemStack?) {
            if (slot == EquipmentSlot.HAND) {
                mainHand = item?.clone() ?: ItemStack.empty()
            } else {
                storedEquipment.setItem(slot, item)
            }
        }

        override fun getItem(slot: EquipmentSlot): ItemStack {
            return if (slot == EquipmentSlot.HAND) mainHand else storedEquipment.getItem(slot)
        }

        override fun clear() {
            mainHand = ItemStack.empty()
            storedEquipment.clear()
        }
    }
}
