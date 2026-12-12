package dev.slne.surf.api.paper.config.type

import io.papermc.paper.math.FinePosition
import io.papermc.paper.math.Position
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.Location

/**
 * A configuration value holding a location in a world that is named by its key.
 *
 * Reading a config never looks the world up, so a config that is loaded before the worlds exist can
 * hold a [ConfigLocation]. A plain [Location] in a config resolves its world while it is read and
 * fails the load while that world is not loaded.
 *
 * The value is written as `world_key`, `x`, `y`, `z`, `yaw` and `pitch`, the keys Paper writes for a
 * [Location].
 */
data class ConfigLocation(
    val worldKey: Key,
    val position: FinePosition,
    val yaw: Float = 0f,
    val pitch: Float = 0f,
) {

    val isWorldLoaded: Boolean
        get() = Bukkit.getWorld(worldKey) != null

    /**
     * Creates a [Location] in the loaded world of [worldKey].
     *
     * @throws IllegalStateException if the world is not loaded
     */
    fun toLocation(): Location {
        val world = Bukkit.getWorld(worldKey) ?: error("World $worldKey is not loaded")

        return Location(world, position.x(), position.y(), position.z(), yaw, pitch)
    }

    companion object {

        /**
         * Creates a [ConfigLocation] from [location].
         *
         * @throws IllegalArgumentException if [location] has no world or its world is unloaded
         */
        fun of(location: Location): ConfigLocation {
            val world = requireNotNull(location.world) { "Location $location has no world" }
            val worldKey = world.key()

            return ConfigLocation(
                worldKey = Key.key(worldKey.namespace(), worldKey.value()),
                position = Position.fine(location.x, location.y, location.z),
                yaw = location.yaw,
                pitch = location.pitch,
            )
        }
    }
}
