package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcEquipment
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/**
 * The equipment in the state of [settings]. Items are copied on the way in and out.
 */
internal class NpcEquipmentView(private val settings: NpcStateSettings) : NpcEquipment<Any> {

    override var mainHand: Any? by SlotItem(NpcEquipmentSlot.MAIN_HAND)
    override var offHand: Any? by SlotItem(NpcEquipmentSlot.OFF_HAND)
    override var helmet: Any? by SlotItem(NpcEquipmentSlot.HELMET)
    override var chestplate: Any? by SlotItem(NpcEquipmentSlot.CHESTPLATE)
    override var leggings: Any? by SlotItem(NpcEquipmentSlot.LEGGINGS)
    override var boots: Any? by SlotItem(NpcEquipmentSlot.BOOTS)

    private class SlotItem(
        private val slot: NpcEquipmentSlot,
    ) : ReadWriteProperty<NpcEquipmentView, Any?> {

        override fun getValue(thisRef: NpcEquipmentView, property: KProperty<*>): Any? {
            val settings = thisRef.settings

            return settings.state.equipment[slot]?.let(settings.platform::copyItem)
        }

        override fun setValue(thisRef: NpcEquipmentView, property: KProperty<*>, value: Any?) {
            val settings = thisRef.settings
            val item = value?.let(settings.platform::copyItem)

            settings.write { state ->
                val equipment = if (item == null) {
                    state.equipment - slot
                } else {
                    state.equipment + (slot to item)
                }

                state.copy(equipment = equipment)
            }
        }
    }
}
