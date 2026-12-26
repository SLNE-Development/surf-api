package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component

/**
 * The settings of an NPC, read from and written to an [NpcState].
 *
 * A write is a pure function from one state to the next, so it may run more than once. Values that
 * need checking or copying are checked and copied before the function is built.
 */
@InternalSurfApi
abstract class NpcStateSettings internal constructor(
    internal val platform: NpcPlatform,
) : NpcSettings {

    abstract val state: NpcState

    /**
     * Replaces the state with [transform] of it.
     */
    internal abstract fun write(transform: (NpcState) -> NpcState)

    override var nameTag: Component?
        get() = state.nameTag
        set(value) {
            write { it.copy(nameTag = value) }
        }

    override var hasNameTagBackground: Boolean
        get() = state.hasNameTagBackground
        set(value) {
            write { it.copy(hasNameTagBackground = value) }
        }

    override var skin: NpcSkin?
        get() = state.skin
        set(value) {
            write { it.copy(skin = value) }
        }

    override var hiddenSkinParts: Set<NpcSkinPart>
        get() = state.hiddenSkinParts
        set(value) {
            val hiddenSkinParts = value.toSet()

            write { it.copy(hiddenSkinParts = hiddenSkinParts) }
        }

    override var pose: NpcPose
        get() = state.pose
        set(value) {
            write { it.copy(pose = value) }
        }

    override var scale: Double
        get() = state.scale
        set(value) {
            require(value in SCALE_RANGE) {
                "The scale $value of an NPC is outside of $SCALE_RANGE."
            }

            write { it.copy(scale = value) }
        }

    override var rotationType: NpcRotationType
        get() = state.rotationType
        set(value) {
            write { it.copy(rotationType = value) }
        }

    override var isVisible: Boolean
        get() = state.isVisible
        set(value) {
            write { it.copy(isVisible = value) }
        }

    override val properties: Map<NpcPropertyKey<*>, Any>
        get() = state.properties.values.associate { it.key to it.value }

    override fun <T : Any> get(key: NpcPropertyKey<T>): T? {
        val property = state.properties[key.key] ?: return null

        require(property.key.type == key.type) {
            "The property ${key.key} holds a ${property.key.type}, not a ${key.type}."
        }

        @Suppress("UNCHECKED_CAST")
        return property.value as T
    }

    override fun <T : Any> set(key: NpcPropertyKey<T>, value: T?) {
        val property = if (value == null) null else NpcProperty(key, value)

        write { state ->
            val properties = if (property == null) {
                state.properties - key.key
            } else {
                state.properties + (key.key to property)
            }

            state.copy(properties = properties)
        }
    }

    override val platformEquipment: NpcEquipment<Any>
        get() = NpcEquipmentView(this)

    private companion object {
        val SCALE_RANGE = 0.0625..16.0
    }
}
