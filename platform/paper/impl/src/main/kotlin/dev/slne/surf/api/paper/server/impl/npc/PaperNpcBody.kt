package dev.slne.surf.api.paper.server.impl.npc

import com.destroystokyo.paper.SkinParts
import com.destroystokyo.paper.profile.ProfileProperty
import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.impl.*
import dev.slne.surf.api.paper.npc.toNpcLocation
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.ItemAttributeModifiers
import io.papermc.paper.datacomponent.item.ResolvableProfile
import net.kyori.adventure.text.Component
import org.bukkit.Color
import org.bukkit.attribute.Attribute
import org.bukkit.entity.*
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import java.util.*

/**
 * The mannequin of one NPC and, while the NPC has a name tag, the text display that rides it.
 *
 * With [viewers] both entities are hidden by default and shown to the viewers of the NPC only.
 * [rotation] turns the mannequin towards single players.
 *
 * The mannequin has no physics, so that the server does not move it when a pose or scale enlarges
 * it, which [isIntact] would report as a lost body. A portal or another block it stands in does not
 * act on it either.
 *
 * A body whose name tag no longer rides the mannequin removes itself at its next change, and a body
 * whose spawn or later name tag is refused removes both entities.
 */
internal class PaperNpcBody(
    private val platform: PaperNpcPlatform,
    private val npc: ManagedNpc,
    private val mannequin: Mannequin,
    private val spawnLocation: NpcLocation,
    private val viewers: PaperNpcViewers?,
    private val rotation: PaperNpcRotation,
) : NpcBody {

    @Volatile
    private var nameTag: TextDisplay? = null

    private val entities: List<Entity>
        get() = listOfNotNull(mannequin, nameTag)

    override val isIntact: Boolean
        get() {
            val tag = nameTag

            return mannequin.isValid &&
                (tag == null || tag.isValid) &&
                mannequin.location.toNpcLocation().isSamePosition(spawnLocation)
        }

    /**
     * Adds the mannequin and its name tag, as [state] describes them, to the world in one call.
     *
     * @return `false` if the world refused one of them; neither is in the world then
     */
    fun spawn(state: NpcState): Boolean {
        setUpAsBodyEntity(mannequin)
        mannequin.isImmovable = true
        mannequin.isCollidable = false
        mannequin.setGravity(false)
        mannequin.setNoPhysics(true)
        mannequin.description = null
        mannequin.show(NpcStateChange(previous = NpcState(state.location), state = state))

        val text = state.nameTag
        if (text != null) {
            val tag = createNameTag(text, state.hasNameTagBackground)
            nameTag = tag
            mannequin.addPassenger(tag)
        }

        platform.rotations[mannequin.uniqueId] = rotation

        val isSpawned = addToWorld(mannequin)
        if (isSpawned) {
            viewers?.update(state.viewers, entities)
            rotation.show(state, isRotationChanged = false)
        }

        return isSpawned
    }

    override fun execute(task: () -> Unit, retired: () -> Unit): Boolean {
        return platform.execute(mannequin, task, retired)
    }

    override fun apply(change: NpcStateChange) {
        val tag = nameTag
        if (tag != null && tag !in mannequin.passengers) {
            remove()
            return
        }

        mannequin.show(change)
        viewers?.update(change.state.viewers, entities)
        showNameTag(change)
        rotation.show(change.state, change.isRotationChanged)
    }

    override fun play(animation: NpcAnimation) {
        when (animation) {
            NpcAnimation.SWING_MAIN_HAND -> mannequin.swingMainHand()
            NpcAnimation.SWING_OFF_HAND -> mannequin.swingOffHand()
            NpcAnimation.HURT -> mannequin.playHurtAnimation(0f)
        }
    }

    override fun remove() {
        val tag = nameTag
        if (tag != null) {
            platform.discard(tag)
        }

        platform.discard(mannequin)
    }

    private fun showNameTag(change: NpcStateChange) {
        val state = change.state
        val text = state.nameTag
        val tag = nameTag

        if (text == null) {
            if (tag != null) {
                nameTag = null
                platform.discard(tag)
            }
        } else if (tag == null) {
            addNameTag(text, state.hasNameTagBackground)
        } else {
            if (change.isNameTagChanged) {
                tag.text(text)
            }
            if (change.isNameTagBackgroundChanged) {
                tag.isDefaultBackground = state.hasNameTagBackground
            }
        }
    }

    /**
     * Mounts the name tag before it enters the world, so that no mount event can refuse it.
     */
    private fun addNameTag(text: Component, hasBackground: Boolean) {
        val tag = createNameTag(text, hasBackground)
        nameTag = tag
        mannequin.addPassenger(tag)

        if (addToWorld(tag)) {
            viewers?.show(tag)
        }
    }

    private fun createNameTag(text: Component, hasBackground: Boolean): TextDisplay {
        val tag = mannequin.world.createEntity(mannequin.location, TextDisplay::class.java)
        setUpAsBodyEntity(tag)
        tag.billboard = Display.Billboard.CENTER
        tag.lineWidth = Int.MAX_VALUE
        tag.backgroundColor = Color.fromARGB(0)
        tag.isDefaultBackground = hasBackground
        tag.text(text)

        return tag
    }

    /**
     * Keeps [entity] out of the saved world, silent and invulnerable, and hides it by default if
     * the body has [viewers].
     */
    private fun setUpAsBodyEntity(entity: Entity) {
        entity.isPersistent = false
        entity.isSilent = true
        entity.isInvulnerable = true
        if (viewers != null) {
            entity.isVisibleByDefault = false
        }
    }

    /**
     * Adds [entity] with its passengers to the world, and removes the whole body if the mannequin
     * or the name tag is not in the world afterwards.
     */
    private fun addToWorld(entity: Entity): Boolean {
        val added = entities
        for (bodyEntity in added) {
            platform.bodyEntities[bodyEntity.uniqueId] = npc
        }

        var isComplete = false
        try {
            mannequin.world.addEntity(entity)
            isComplete = added.all { it.isValid }
        } finally {
            if (!isComplete) {
                remove()
                platform.rotations.remove(mannequin.uniqueId)
            }
        }

        return isComplete
    }
}

/**
 * Writes what [change] changed, so that unchanged settings cause no packet.
 */
private fun Mannequin.show(change: NpcStateChange) {
    val state = change.state

    if (change.isRotationChanged) {
        setRotation(state.location.yaw, state.location.pitch)
    }
    if (change.isSkinChanged) {
        profile = profileOf(state.skin)
    }
    if (change.isHiddenSkinPartsChanged) {
        setSkinParts(skinPartsWithout(state.hiddenSkinParts))
    }
    if (change.isPoseChanged) {
        setPose(state.pose.toBukkit(), true)
    }
    if (change.isScaleChanged) {
        checkNotNull(getAttribute(Attribute.SCALE)).baseValue = state.scale
    }
    for (slot in change.changedSlots) {
        val item = state.equipment[slot] as ItemStack?
        equipment.setItem(slot.toBukkit(), item?.withoutModifiersAndEnchantments(), true)
    }
}

/**
 * A copy of this item for a mannequin to wear, without attribute modifiers and enchantments. Both
 * can change attributes of the mannequin, its scale for example, which the server would send in a
 * packet of their own. An enchanted item keeps its glint.
 */
internal fun ItemStack.withoutModifiersAndEnchantments(): ItemStack {
    val copy = clone()
    copy.setData(
        DataComponentTypes.ATTRIBUTE_MODIFIERS,
        ItemAttributeModifiers.itemAttributes().build(),
    )

    if (copy.enchantments.isNotEmpty()) {
        if (!copy.hasData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE)) {
            copy.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true)
        }
        copy.unsetData(DataComponentTypes.ENCHANTMENTS)
    }

    return copy
}

/**
 * The static profile of [skin]. Its id comes from the textures, so that equal skins share it.
 */
private fun profileOf(skin: NpcSkin?): ResolvableProfile {
    if (skin == null) return Mannequin.defaultProfile()

    return ResolvableProfile.resolvableProfile()
        .uuid(UUID.nameUUIDFromBytes(skin.value.toByteArray()))
        .addProperty(ProfileProperty("textures", skin.value, skin.signature))
        .build()
}

/**
 * Every skin layer without [hidden].
 *
 * A spawn leaves out a value equal to the default of the entity, which is `0` for the skin layers,
 * and a client then shows all of them. With every layer hidden the value therefore carries a bit
 * that no layer uses.
 */
private fun skinPartsWithout(hidden: Set<NpcSkinPart>): SkinParts {
    val parts = SkinParts.allParts()
    for (part in hidden) {
        when (part) {
            NpcSkinPart.CAPE -> parts.setCapeEnabled(false)
            NpcSkinPart.JACKET -> parts.setJacketEnabled(false)
            NpcSkinPart.LEFT_SLEEVE -> parts.setLeftSleeveEnabled(false)
            NpcSkinPart.RIGHT_SLEEVE -> parts.setRightSleeveEnabled(false)
            NpcSkinPart.LEFT_PANTS -> parts.setLeftPantsEnabled(false)
            NpcSkinPart.RIGHT_PANTS -> parts.setRightPantsEnabled(false)
            NpcSkinPart.HAT -> parts.setHatsEnabled(false)
        }
    }
    if (parts.raw != 0) return parts

    return object : SkinParts by parts {
        override fun getRaw(): Int = UNUSED_SKIN_PART_BIT
    }
}

private const val UNUSED_SKIN_PART_BIT = 0x80

private fun NpcPose.toBukkit(): Pose {
    return when (this) {
        NpcPose.STANDING -> Pose.STANDING
        NpcPose.SNEAKING -> Pose.SNEAKING
        NpcPose.SWIMMING -> Pose.SWIMMING
        NpcPose.FALL_FLYING -> Pose.FALL_FLYING
        NpcPose.SLEEPING -> Pose.SLEEPING
    }
}

private fun NpcEquipmentSlot.toBukkit(): EquipmentSlot {
    return when (this) {
        NpcEquipmentSlot.MAIN_HAND -> EquipmentSlot.HAND
        NpcEquipmentSlot.OFF_HAND -> EquipmentSlot.OFF_HAND
        NpcEquipmentSlot.HELMET -> EquipmentSlot.HEAD
        NpcEquipmentSlot.CHESTPLATE -> EquipmentSlot.CHEST
        NpcEquipmentSlot.LEGGINGS -> EquipmentSlot.LEGS
        NpcEquipmentSlot.BOOTS -> EquipmentSlot.FEET
    }
}
