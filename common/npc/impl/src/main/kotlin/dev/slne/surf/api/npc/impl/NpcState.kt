package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import java.util.*

/**
 * Everything an NPC is at one moment.
 *
 * Immutable: a change creates a new state, so a thread that holds one sees all of it.
 *
 * @property equipment the items by slot, without an entry for an empty slot; the items are private
 *   copies that must not be changed
 * @property properties the set properties, by the [NpcPropertyKey.key] of their key
 * @property viewers the players who see a viewer NPC; empty for a global NPC
 */
@InternalSurfApi
data class NpcState(
    val location: NpcLocation,
    val nameTag: Component? = null,
    val hasNameTagBackground: Boolean = false,
    val skin: NpcSkin? = null,
    val hiddenSkinParts: Set<NpcSkinPart> = emptySet(),
    val pose: NpcPose = NpcPose.STANDING,
    val scale: Double = 1.0,
    val rotationType: NpcRotationType = NpcRotationType.FIXED,
    val isVisible: Boolean = true,
    val equipment: Map<NpcEquipmentSlot, Any> = emptyMap(),
    val properties: Map<Key, NpcProperty> = emptyMap(),
    val viewers: Set<UUID> = emptySet(),
    val isDeleted: Boolean = false,
)

/**
 * A stored property value and the key it was stored under, which carries its type.
 */
@InternalSurfApi
class NpcProperty(val key: NpcPropertyKey<*>, val value: Any)

/**
 * A slot of [NpcEquipment].
 */
@InternalSurfApi
enum class NpcEquipmentSlot {
    MAIN_HAND,
    OFF_HAND,
    HELMET,
    CHESTPLATE,
    LEGGINGS,
    BOOTS,
}
