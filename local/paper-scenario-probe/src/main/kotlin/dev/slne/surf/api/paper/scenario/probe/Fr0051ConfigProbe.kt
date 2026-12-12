package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.config.ConfigHandle
import dev.slne.surf.api.config.SurfConfig
import dev.slne.surf.api.paper.config.type.ConfigLocation
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.spring.SpringComponent
import io.papermc.paper.math.Position
import kotlinx.coroutines.withContext
import net.kyori.adventure.key.Key
import org.bukkit.Location
import org.bukkit.Server
import org.spongepowered.configurate.objectmapping.ConfigSerializable

/**
 * An eager config with a location, as plugins use for spawn and warp points.
 */
@ConfigSerializable
@SurfConfig("fr0051-places.yml")
data class Fr0051Places(
    val spawn: ConfigLocation = ConfigLocation(
        worldKey = Key.key("minecraft:overworld"),
        position = Position.fine(0.0, 64.0, 0.0),
    ),
)

/**
 * `fr0051-save-spawn <world>`: stores a location in the world as the config's spawn and saves the
 * file, as an admin command would, and replies with the stored location.
 */
@SpringComponent
class Fr0051SaveSpawnProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val places: ConfigHandle<Fr0051Places>,
) : ProbeAction {

    override val name = "fr0051-save-spawn"

    override suspend fun run(arguments: List<String>): String {
        val world = server.getWorld(arguments.single())
            ?: throw IllegalArgumentException("no world ${arguments.single()}")

        return withContext(dispatchers.main) {
            val updated = places.update { current ->
                current.copy(spawn = ConfigLocation.of(Location(world, 8.0, 64.0, 8.0)))
            }

            updated.spawn.toLocation().world.name
        }
    }
}
