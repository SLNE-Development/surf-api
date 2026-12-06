package dev.slne.surf.api.paper.nms.common

import org.bukkit.inventory.ItemStack

/**
 * One edit of a player's storage slots through a list of copies.
 *
 * Entry n of [items] stands for storage slot n. After the edit, a slot counts as changed when its
 * entry was replaced, removed or changed in place; a slot past the end of a shortened list counts
 * as emptied, and entries beyond the storage slots are ignored.
 *
 * @param storedItems the items of the storage slots before the edit, an empty stack for an empty
 * slot; the edit never changes them
 */
class StorageSlotsEdit(storedItems: List<ItemStack>) {

    private val storedItems = storedItems.map(ItemStack::clone)
    private val handedOutItems = this.storedItems.map(ItemStack::clone)

    /**
     * The copies the edit changes.
     */
    val items: MutableList<ItemStack> = ArrayList(handedOutItems)

    /**
     * Returns the item that [slot] holds after the edit, when the edit changed it, else `null`.
     */
    fun changedItem(slot: Int): ItemStack? {
        val item = items.getOrElse(slot) { ItemStack.empty() }
        val isChanged = item !== handedOutItems[slot] || item != storedItems[slot]

        return if (isChanged) item else null
    }

    /**
     * Returns the storage slots after the edit, one entry per stored slot.
     *
     * [heldSlot] holds [mainHand] unless the edit changed its entry.
     */
    fun editedStorage(heldSlot: Int, mainHand: ItemStack): List<ItemStack> {
        return storedItems.indices.map { slot ->
            changedItem(slot) ?: if (slot == heldSlot) mainHand else storedItems[slot]
        }
    }
}
