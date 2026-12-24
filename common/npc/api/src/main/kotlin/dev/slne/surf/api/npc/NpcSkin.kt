package dev.slne.surf.api.npc

import kotlinx.serialization.Serializable

/**
 * The skin of an NPC, given as the textures property of a player profile.
 *
 * @property value the Base64 value of the textures property
 * @property signature the signature of [value], or `null` if it is unsigned
 */
@Serializable
data class NpcSkin(
    val value: String,
    val signature: String? = null,
)
