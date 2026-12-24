package dev.slne.surf.api.npc

import dev.slne.surf.api.messages.adventure.buildText
import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component
import org.jetbrains.annotations.ApiStatus

/**
 * Marks the receivers of the NPC DSL, so that a nested block cannot reach an outer one implicitly.
 */
@DslMarker
annotation class NpcDsl

/**
 * What an NPC looks like and how it behaves.
 *
 * An [Npc], the [NpcBuilder] that creates one and the block of [Npc.update] offer the same
 * settings.
 *
 * Thread-safe on an [Npc]: every member may be read and written from any thread. A write never
 * waits for a region, and players see it after a following tick.
 */
@NpcDsl
@ApiStatus.NonExtendable
interface NpcSettings {

    /**
     * The text above the NPC, which may have several lines, or `null`, the default, for none.
     */
    var nameTag: Component?

    /**
     * Whether the name tag has a background. Defaults to `false`.
     */
    var hasNameTagBackground: Boolean

    /**
     * The skin, or `null`, the default, for the default skin.
     */
    var skin: NpcSkin?

    /**
     * The skin layers that the NPC does not show, whatever its [skin]. Empty by default.
     *
     * Writing copies the set: changing it afterwards does not change the NPC.
     */
    var hiddenSkinParts: Set<NpcSkinPart>

    /**
     * The pose. Defaults to [NpcPose.STANDING].
     */
    var pose: NpcPose

    /**
     * The size relative to a player, from `0.0625` to `16.0`. Defaults to `1.0`.
     *
     * Writing a value outside that range throws an [IllegalArgumentException].
     */
    var scale: Double

    /**
     * How the NPC turns. Defaults to [NpcRotationType.FIXED].
     */
    var rotationType: NpcRotationType

    /**
     * Whether the NPC has a body. `false` removes it from the world and keeps the state. Defaults
     * to `true`.
     */
    var isVisible: Boolean

    /**
     * A snapshot of the properties that are set.
     */
    val properties: Map<NpcPropertyKey<*>, Any>

    /**
     * Returns the value of the property [key], or `null` if it is not set.
     *
     * @throws IllegalArgumentException if the value was stored under an equal key of another type
     */
    operator fun <T : Any> get(key: NpcPropertyKey<T>): T?

    /**
     * Sets the property [key] to [value], or removes it if [value] is `null`.
     */
    operator fun <T : Any> set(key: NpcPropertyKey<T>, value: T?)

    /**
     * Backs the `equipment` extension of each platform, whose item type is that platform's.
     */
    @InternalSurfApi
    val platformEquipment: NpcEquipment<Any>
}

/**
 * Sets [NpcSettings.nameTag] to the text that [block] builds.
 *
 * [block] runs at once on the calling thread.
 */
inline fun NpcSettings.nameTag(block: SurfComponentBuilder.() -> Unit) {
    nameTag = buildText(block)
}
