package dev.slne.surf.api.npc.contract

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.impl.NpcEquipmentSlot
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component

/**
 * Longer than a swing, during which a server drops the next one.
 */
private const val SWING_TICKS = 10

private val NAME_TAG = Component.text("Shop\nclosed")

private val SKIN = NpcSkin(value = "eyJ0ZXh0dXJlcyI6e319")

private val HIDDEN_SKIN_PARTS = setOf(NpcSkinPart.CAPE, NpcSkinPart.HAT)

private val ITEM_TYPES = mapOf(
    NpcEquipmentSlot.MAIN_HAND to Key.key("diamond_sword"),
    NpcEquipmentSlot.OFF_HAND to Key.key("shield"),
    NpcEquipmentSlot.HELMET to Key.key("iron_helmet"),
    NpcEquipmentSlot.CHESTPLATE to Key.key("iron_chestplate"),
    NpcEquipmentSlot.LEGGINGS to Key.key("iron_leggings"),
    NpcEquipmentSlot.BOOTS to Key.key("iron_boots"),
)

private val createdWithEverySetting = NpcContractCase(
    "a new NPC appears with every setting of its builder",
) {
    val player = joinedPlayer()
    npcs.globalNpc(name = "keeper", location = origin.copy(yaw = 90f, pitch = 20f)) {
        nameTag = NAME_TAG
        hasNameTagBackground = true
        skin = SKIN
        hiddenSkinParts = HIDDEN_SKIN_PARTS
        pose = NpcPose.SNEAKING
        scale = 2.0

        for ((slot, type) in ITEM_TYPES) {
            equip(slot, createItem(type))
        }
    }

    val seen = awaitNpc(player, "an NPC with a name tag") { it.nameTag != null }

    expectEquals(NAME_TAG, seen.nameTag, "the name tag")
    expectEquals(true, seen.hasNameTagBackground, "the name tag background")
    expectEquals(SKIN, seen.skin, "the skin")
    expectEquals(HIDDEN_SKIN_PARTS, seen.hiddenSkinParts, "the hidden skin parts")
    expectEquals(NpcPose.SNEAKING, seen.pose, "the pose")
    expectEquals(2.0, seen.scale, "the scale")
    expectEquals(ITEM_TYPES, seen.equipment, "the equipment")
    expect(isTurnedTo(seen, yaw = 90f, pitch = 20f)) { "The NPC is turned to ${seen.location}." }
    expectEquals(0, player.strayNameTags, "the name tags without a mannequin")
}

private val everySkinPartHidden = NpcContractCase(
    "a player who arrives later sees no skin layer of an NPC that hides all of them",
) {
    val allParts = NpcSkinPart.entries.toSet()
    val early = joinedPlayer()
    npcs.globalNpc(name = "keeper", location = origin) { hiddenSkinParts = allParts }
    awaitNpc(early, "every skin layer hidden") { it.hiddenSkinParts == allParts }
    runTicks(SETTLE_TICKS)

    val late = joinedPlayer(at(x = 3.0))

    awaitNpc(late, "the hidden skin parts") { it.hiddenSkinParts == allParts }
}

private val equipmentSlots = NpcContractCase(
    "each equipment slot shows its item, and null empties that slot only",
) {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin)
    val before = awaitNpc(player)
    val worn = HashMap<NpcEquipmentSlot, Key>()

    for ((slot, type) in ITEM_TYPES) {
        npc.equip(slot, createItem(type))
        worn[slot] = type
        awaitNpc(player, "the item in $slot") { it.equipment == worn }
    }

    for (slot in ITEM_TYPES.keys) {
        npc.equip(slot, null)
        worn.remove(slot)
        awaitNpc(player, "the empty slot $slot") { it.equipment == worn }
    }

    expectEquals(before.entityId, awaitNpc(player).entityId, "the body")
}

private val groupedChanges = NpcContractCase(
    "an update shows all its changes on the same body, and one that throws shows none",
) {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin)
    val before = awaitNpc(player)

    npc.update {
        nameTag = NAME_TAG
        pose = NpcPose.SNEAKING
        scale = 2.0
        equip(NpcEquipmentSlot.HELMET, createItem(Key.key("iron_helmet")))
    }

    val updated = awaitNpc(player, "every change of the update") { seen ->
        seen.nameTag == NAME_TAG &&
            seen.pose == NpcPose.SNEAKING &&
            seen.scale == 2.0 &&
            seen.equipment.keys == setOf(NpcEquipmentSlot.HELMET)
    }
    expectEquals(before.entityId, updated.entityId, "the body")

    expectFailure<IllegalStateException>("an update whose block throws") {
        npc.update {
            scale = 3.0
            error("The block fails.")
        }
    }
    runTicks(SETTLE_TICKS)

    expectEquals(updated, awaitNpc(player), "the NPC after the failed update")
}

private val nameTagAddedAndRemoved = NpcContractCase(
    "a name tag is added and removed without a new body",
) {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin)
    val before = awaitNpc(player)
    expectEquals(null, before.nameTag, "the name tag")

    npc.nameTag = NAME_TAG
    val tagged = awaitNpc(player, "the name tag") { it.nameTag == NAME_TAG }

    npc.nameTag = null
    val bare = awaitNpc(player, "the missing name tag") { it.nameTag == null }

    expectEquals(before.entityId, tagged.entityId, "the body with the name tag")
    expectEquals(before.entityId, bare.entityId, "the body without the name tag")
    expectEquals(0, player.strayNameTags, "the name tags without a mannequin")
}

private val uniqueNames = NpcContractCase(
    "a name is unique within the plugin and free again after a delete",
) {
    val player = joinedPlayer()
    val first = npcs.globalNpc(name = "keeper", location = origin)

    expectFailure<IllegalArgumentException>("a taken name") {
        npcs.viewerNpc(name = "keeper", location = at(x = 4.0))
    }
    expectEquals(first, npcs["keeper"], "the NPC of the name")

    first.delete()
    val second = npcs.globalNpc(name = "keeper", location = at(x = 4.0))

    expectEquals(second, npcs["keeper"], "the NPC of the name")
    awaitNpc(player, "the second NPC only") { it.location.isSamePosition(at(x = 4.0)) }
}

private val animations = NpcContractCase(
    "an animation plays once on the body, and without a body it is dropped",
) {
    val player = joinedPlayer()
    val npc = npcs.globalNpc(name = "keeper", location = origin)
    awaitNpc(player)
    npc.isVisible = false
    awaitNoNpc(player)

    npc.playAnimation(NpcAnimation.HURT)
    npc.isVisible = true
    awaitNpc(player)
    runTicks(SETTLE_TICKS)
    expectEquals(emptyList(), awaitNpc(player).animations, "the animations of the new body")

    val played = ArrayList<NpcAnimation>()
    for (animation in NpcAnimation.entries) {
        npc.playAnimation(animation)
        played.add(animation)
        awaitNpc(player, "the animation $animation") { it.animations == played }
        runTicks(SWING_TICKS)
    }

    runTicks(SETTLE_TICKS)
    expectEquals(played, awaitNpc(player).animations, "the animations")
}

internal val settingCases: List<NpcContractCase> = listOf(
    createdWithEverySetting,
    settingCase(
        setting = "name tag",
        expected = NAME_TAG,
        write = { nameTag = NAME_TAG },
        read = SeenNpc::nameTag,
    ),
    settingCase(
        setting = "name tag background",
        expected = true,
        write = { hasNameTagBackground = true },
        read = SeenNpc::hasNameTagBackground,
        configure = { nameTag = NAME_TAG },
    ),
    settingCase(setting = "skin", expected = SKIN, write = { skin = SKIN }, read = SeenNpc::skin),
    settingCase(
        setting = "set of hidden skin parts",
        expected = HIDDEN_SKIN_PARTS,
        write = { hiddenSkinParts = HIDDEN_SKIN_PARTS },
        read = SeenNpc::hiddenSkinParts,
    ),
    settingCase(
        setting = "pose",
        expected = NpcPose.SLEEPING,
        write = { pose = NpcPose.SLEEPING },
        read = SeenNpc::pose,
    ),
    settingCase(setting = "scale", expected = 2.0, write = { scale = 2.0 }, read = SeenNpc::scale),
    everySkinPartHidden,
    equipmentSlots,
    groupedChanges,
    nameTagAddedAndRemoved,
    uniqueNames,
    animations,
)

private fun <T> settingCase(
    setting: String,
    expected: T,
    write: NpcSettings.() -> Unit,
    read: (SeenNpc) -> T,
    configure: NpcBuilder.() -> Unit = {},
): NpcContractCase {
    return NpcContractCase("a new $setting shows on the same body") {
        val player = joinedPlayer()
        val npc = npcs.globalNpc(name = "keeper", location = origin, configure = configure)
        val before = awaitNpc(player)

        npc.write()

        val after = awaitNpc(player, "the new $setting") { read(it) == expected }
        expectEquals(before.entityId, after.entityId, "the body")
        expectEquals(0, player.strayNameTags, "the name tags without a mannequin")
    }
}

private fun NpcSettings.equip(slot: NpcEquipmentSlot, item: Any?) {
    val equipment = platformEquipment

    when (slot) {
        NpcEquipmentSlot.MAIN_HAND -> equipment.mainHand = item
        NpcEquipmentSlot.OFF_HAND -> equipment.offHand = item
        NpcEquipmentSlot.HELMET -> equipment.helmet = item
        NpcEquipmentSlot.CHESTPLATE -> equipment.chestplate = item
        NpcEquipmentSlot.LEGGINGS -> equipment.leggings = item
        NpcEquipmentSlot.BOOTS -> equipment.boots = item
    }
}
