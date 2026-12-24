package dev.slne.surf.api.npc

import org.jetbrains.annotations.ApiStatus

/**
 * The items an NPC holds and wears, one property per slot.
 *
 * `null` empties one slot. Items are copied: changing an item after setting or reading it does not
 * change the NPC.
 *
 * The thread contract is that of the [NpcSettings] it belongs to.
 *
 * @param I the item type of the platform
 */
@ApiStatus.NonExtendable
interface NpcEquipment<I : Any> {
    var mainHand: I?
    var offHand: I?
    var helmet: I?
    var chestplate: I?
    var leggings: I?
    var boots: I?
}
