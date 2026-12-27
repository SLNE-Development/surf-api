package dev.slne.surf.api.paper.npc

import dev.slne.surf.api.npc.NpcLocation
import org.bukkit.Bukkit
import org.bukkit.Location

/**
 * Returns the position and rotation of this location, with the key of its world.
 *
 * @throws IllegalArgumentException if this location has no world or its world is unloaded
 */
fun Location.toNpcLocation(): NpcLocation {
    val world = requireNotNull(world) { "The location has no world." }

    return NpcLocation(worldKey = world.key(), x = x, y = y, z = z, yaw = yaw, pitch = pitch)
}

/**
 * Returns this location in the world with its [key][NpcLocation.worldKey], or `null` while no such
 * world is loaded.
 */
fun NpcLocation.toLocation(): Location? {
    val world = Bukkit.getWorld(worldKey) ?: return null

    return Location(world, x, y, z, yaw, pitch)
}
