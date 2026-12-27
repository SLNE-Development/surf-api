package dev.slne.surf.api.paper.npc

import com.destroystokyo.paper.profile.PlayerProfile
import dev.slne.surf.api.npc.NpcSkin

/**
 * Returns the skin of this profile, or `null` if the profile has no textures.
 *
 * Nothing is looked up. For the skin of a player name, complete a profile asynchronously first, for
 * example with [PlayerProfile.update].
 */
fun PlayerProfile.toNpcSkin(): NpcSkin? {
    val textures = properties.firstOrNull { it.name == "textures" } ?: return null

    return NpcSkin(value = textures.value, signature = textures.signature)
}
