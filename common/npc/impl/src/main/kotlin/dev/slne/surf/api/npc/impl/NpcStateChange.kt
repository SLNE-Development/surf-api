package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.shared.api.util.InternalSurfApi

/**
 * The differences between two states of an NPC that its body can show.
 *
 * @property previous the state the body shows
 * @property state the state it has to show
 */
@InternalSurfApi
class NpcStateChange(private val previous: NpcState, val state: NpcState) {

    /**
     * Whether the world or the coordinates differ.
     */
    val isPositionChanged: Boolean
        get() = !previous.location.isSamePosition(state.location)

    /**
     * Whether the yaw or the pitch differs.
     */
    val isRotationChanged: Boolean
        get() = !previous.location.isSameRotation(state.location)

    val isVisibilityChanged: Boolean
        get() = previous.isVisible != state.isVisible

    val isNameTagChanged: Boolean
        get() = previous.nameTag != state.nameTag

    val isNameTagBackgroundChanged: Boolean
        get() = previous.hasNameTagBackground != state.hasNameTagBackground

    val isSkinChanged: Boolean
        get() = previous.skin != state.skin

    val isHiddenSkinPartsChanged: Boolean
        get() = previous.hiddenSkinParts != state.hiddenSkinParts

    val isPoseChanged: Boolean
        get() = previous.pose != state.pose

    val isScaleChanged: Boolean
        get() = previous.scale != state.scale

    val isRotationTypeChanged: Boolean
        get() = previous.rotationType != state.rotationType

    /**
     * The equipment slots whose item differs, including those that were emptied.
     */
    val changedSlots: List<NpcEquipmentSlot>
        get() {
            return NpcEquipmentSlot.entries.filter { slot ->
                previous.equipment[slot] != state.equipment[slot]
            }
        }

    val isViewersChanged: Boolean
        get() = previous.viewers != state.viewers
}
