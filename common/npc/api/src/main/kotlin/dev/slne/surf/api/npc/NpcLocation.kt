package dev.slne.surf.api.npc

import dev.slne.surf.api.serialization.SurfSerializerModule
import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import net.kyori.adventure.key.Key

/**
 * A position and rotation in a world, without a platform type.
 *
 * The world is named by its key: on Paper the key of the Bukkit world, on Minestom the world key
 * that surf-api gives every instance.
 *
 * The world need not be loaded. A stored location stays valid as long as the server has a world
 * with its key. A Paper world keeps its key across restarts, a Minestom instance only if the server
 * sets it.
 *
 * Serializing it needs a format that contains [SurfSerializerModule.all].
 *
 * @property worldKey the key of the world
 * @property yaw the horizontal rotation in degrees
 * @property pitch the vertical rotation in degrees
 */
@Serializable
data class NpcLocation(
    val worldKey: @Contextual Key,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
) {

    /**
     * Whether [other] has the same world and coordinates; yaw and pitch may differ.
     */
    fun isSamePosition(other: NpcLocation): Boolean {
        return worldKey == other.worldKey && x == other.x && y == other.y && z == other.z
    }

    /**
     * Whether [other] has the same yaw and pitch; world and coordinates may differ.
     */
    fun isSameRotation(other: NpcLocation): Boolean {
        return yaw == other.yaw && pitch == other.pitch
    }
}
