@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.nms.common

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPlayerBridge.PlayerInventoryEdit
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack

/**
 * Runs [edit] against the live inventory of this player.
 *
 * [PlayerInventoryEdit.items] holds copies of the storage slots; the slots [StorageSlotsEdit]
 * reports as changed are written back after [edit] returned, and none when it throws. The
 * equipment is the player's live equipment, so a main hand set through it stays unless [edit]
 * also changed the entry of the held slot.
 *
 * Call it on the thread that owns the player.
 */
fun Player.editLiveInventory(edit: (PlayerInventoryEdit) -> Unit) {
    val storedItems = inventory.storageContents.map { item -> item ?: ItemStack.empty() }
    val storageSlots = StorageSlotsEdit(storedItems)

    edit(PlayerInventoryEdit(storageSlots.items, equipment))

    for (slot in storedItems.indices) {
        val item = storageSlots.changedItem(slot) ?: continue

        inventory.setItem(slot, item)
    }
}
