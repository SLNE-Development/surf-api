package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.glow.SurfGlowingApi
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.format.NamedTextColor
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.entity.ArmorStand
import org.bukkit.entity.Entity
import java.util.concurrent.ConcurrentHashMap

/**
 * The entities the tour probe spawned, by entity id.
 */
@SpringComponent
class TourEntities {

    private val entities = ConcurrentHashMap<Int, Entity>()

    fun add(entity: Entity) {
        entities[entity.entityId] = entity
    }

    operator fun get(entityId: String): Entity {
        return entities[entityId.toInt()] ?: throw IllegalArgumentException("no entity $entityId")
    }
}

/**
 * `spawn-stand <player>`: spawns an armor stand without gravity two blocks east of the player and
 * replies with its entity id.
 */
@SpringComponent
class SpawnStandProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val entities: TourEntities,
) : ProbeAction {

    override val name = "spawn-stand"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val player = server.onlinePlayer(arguments.single())
            val location = withContext(dispatchers.entity(player)) {
                player.location.add(EAST_OFFSET, 0.0, 0.0)
            }

            withContext(dispatchers.region(location)) {
                val stand = location.world.spawn(location, ArmorStand::class.java) { spawned ->
                    spawned.setGravity(false)
                }
                entities.add(stand)

                stand.entityId.toString()
            }
        }
    }

    private companion object {
        const val EAST_OFFSET = 2.0
    }
}

/**
 * `glow-entity <player> <entity id> <color>` and `unglow-entity <player> <entity id>`: makes a
 * spawned entity glow for the player, or stops it, from the thread that owns the entity.
 */
@SpringComponent
class GlowEntityProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val entities: TourEntities,
    private val glowing: SurfGlowingApi,
) : ProbeAction {

    override val name = "glow-entity"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (playerName, entityId, color) = arguments
            val player = server.onlinePlayer(playerName)
            val entity = entities[entityId]

            withContext(dispatchers.entity(entity)) {
                glowing.makeGlowing(entity, player, NamedTextColor.NAMES.value(color.lowercase()))
            }

            "ok"
        }
    }
}

@SpringComponent
class UnglowEntityProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val entities: TourEntities,
    private val glowing: SurfGlowingApi,
) : ProbeAction {

    override val name = "unglow-entity"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val (playerName, entityId) = arguments
            val player = server.onlinePlayer(playerName)
            val entity = entities[entityId]

            withContext(dispatchers.entity(entity)) {
                glowing.removeGlowing(entity, player)
            }

            "ok"
        }
    }
}

/**
 * `glow-block <player> <x> <y> <z> <color>` and `unglow-block <player> <x> <y> <z>`: makes the
 * block at the position glow for the player, or stops it, from the thread that owns the block.
 */
@SpringComponent
class GlowBlockProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val glowing: SurfGlowingApi,
) : ProbeAction {

    override val name = "glow-block"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val player = server.onlinePlayer(arguments.first())
            val location = blockLocation(server.worlds.first(), arguments.drop(1))
            val color = NamedTextColor.NAMES.value(arguments[COLOR_ARGUMENT].lowercase())

            withContext(dispatchers.region(location)) {
                glowing.makeGlowing(location.block, player, checkNotNull(color))
            }

            "ok"
        }
    }

    private companion object {
        const val COLOR_ARGUMENT = 4
    }
}

@SpringComponent
class UnglowBlockProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val glowing: SurfGlowingApi,
) : ProbeAction {

    override val name = "unglow-block"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val player = server.onlinePlayer(arguments.first())
            val location = blockLocation(server.worlds.first(), arguments.drop(1))

            withContext(dispatchers.region(location)) {
                glowing.removeGlowing(location.block, player)
            }

            "ok"
        }
    }
}

private fun blockLocation(world: World, coordinates: List<String>): Location {
    val (x, y, z) = coordinates.take(3).map(String::toInt)

    return Location(world, x.toDouble(), y.toDouble(), z.toDouble())
}
