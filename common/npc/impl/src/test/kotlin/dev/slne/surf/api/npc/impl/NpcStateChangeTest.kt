package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.*
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

class NpcStateChangeTest {

    private val state = NpcState(SPAWN)

    @Test
    fun `equal states differ in nothing`() {
        assertEquals(emptyList(), differences(state.copy()))
    }

    @Test
    fun `each changed setting is the only difference`() {
        val changed = mapOf(
            "position" to state.copy(location = SPAWN.copy(y = 65.0)),
            "rotation" to state.copy(location = SPAWN.copy(pitch = 10f)),
            "visibility" to state.copy(isVisible = false),
            "nameTag" to state.copy(nameTag = Component.text("Shop")),
            "nameTagBackground" to state.copy(hasNameTagBackground = true),
            "skin" to state.copy(skin = NpcSkin(value = "night")),
            "hiddenSkinParts" to state.copy(hiddenSkinParts = setOf(NpcSkinPart.CAPE)),
            "pose" to state.copy(pose = NpcPose.SNEAKING),
            "scale" to state.copy(scale = 2.0),
            "rotationType" to state.copy(rotationType = NpcRotationType.PER_PLAYER),
            "viewers" to state.copy(viewers = setOf(UUID.randomUUID())),
        )

        for ((difference, next) in changed) {
            assertEquals(listOf(difference), differences(next))
        }
    }

    @Test
    fun `another world is another position`() {
        val next = state.copy(location = SPAWN.copy(worldKey = Key.key("the_nether")))

        assertEquals(listOf("position"), differences(next))
    }

    @Test
    fun `only the slots that differ are reported`() {
        val previous = state.copy(
            equipment = mapOf(
                NpcEquipmentSlot.MAIN_HAND to FakeItem("emerald"),
                NpcEquipmentSlot.HELMET to FakeItem("cap"),
            ),
        )
        val next = state.copy(
            equipment = mapOf(
                NpcEquipmentSlot.MAIN_HAND to FakeItem("emerald"),
                NpcEquipmentSlot.BOOTS to FakeItem("boot"),
            ),
        )

        val change = NpcStateChange(previous = previous, state = next)

        assertEquals(listOf(NpcEquipmentSlot.HELMET, NpcEquipmentSlot.BOOTS), change.changedSlots)
    }

    @Test
    fun `properties and deletion show on no body`() {
        val property = NpcProperty(key = npcPropertyKey<String>(KEY), value = "main")
        val next = state.copy(properties = mapOf(KEY to property), isDeleted = true)

        assertEquals(emptyList(), differences(next))
    }

    private fun differences(next: NpcState): List<String> {
        val change = NpcStateChange(previous = state, state = next)
        val flags = listOf(
            "position" to change.isPositionChanged,
            "rotation" to change.isRotationChanged,
            "visibility" to change.isVisibilityChanged,
            "nameTag" to change.isNameTagChanged,
            "nameTagBackground" to change.isNameTagBackgroundChanged,
            "skin" to change.isSkinChanged,
            "hiddenSkinParts" to change.isHiddenSkinPartsChanged,
            "pose" to change.isPoseChanged,
            "scale" to change.isScaleChanged,
            "rotationType" to change.isRotationTypeChanged,
            "equipment" to change.changedSlots.isNotEmpty(),
            "viewers" to change.isViewersChanged,
        )

        return flags
            .filter { (_, isChanged) -> isChanged }
            .map { (name, _) -> name }
    }

    private companion object {
        val KEY = Key.key("shop", "id")
    }
}
