@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsViewerRotationBridge
import dev.slne.surf.api.paper.npc.player
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import net.kyori.adventure.text.Component
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.entity.Mannequin
import org.bukkit.entity.TextDisplay
import org.bukkit.plugin.Plugin
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * NPCs of the probe plugin, which the NPC scenarios create and change:
 *
 * - `npc global <name> <x> <y> <z> <yaw> <pitch> <rotation type> [<name tag>]`
 * - `npc viewer <name> <x> <y> <z> <player>...`
 * - `npc add|remove <name> <player>`
 * - `npc pose <name> <pose>` and `npc scale <name> <scale>`
 * - `npc delete <name>`
 * - `npc clicks` replies with the clicks since the last request, or `none`
 *
 * The NPCs are in the server's first world.
 */
@SpringComponent
class NpcProbe(
    private val server: Server,
    private val npcs: SurfNpcs,
) : ProbeAction {

    override val name = "npc"

    private val clicks = ConcurrentLinkedQueue<String>()

    override suspend fun run(arguments: List<String>): String {
        val rest = arguments.drop(1)

        return when (val verb = arguments.first()) {
            "global" -> createGlobal(rest)
            "viewer" -> createViewer(rest)
            "add" -> viewerNpc(rest[0]).addViewer(uuidOf(rest[1])).toString()
            "remove" -> viewerNpc(rest[0]).removeViewer(uuidOf(rest[1])).toString()
            "pose" -> {
                npc(rest[0]).pose = NpcPose.valueOf(rest[1])
                "ok"
            }

            "scale" -> {
                npc(rest[0]).scale = rest[1].toDouble()
                "ok"
            }

            "delete" -> npc(rest[0]).delete().toString()
            "clicks" -> drainClicks()
            else -> throw IllegalArgumentException("no verb $verb")
        }
    }

    private fun createGlobal(arguments: List<String>): String {
        val (name, x, y, z) = arguments
        val (yaw, pitch, type) = arguments.drop(4)
        val location = location(x, y, z).copy(yaw = yaw.toFloat(), pitch = pitch.toFloat())

        npcs.globalNpc(name, location) {
            rotationType = NpcRotationType.valueOf(type)
            nameTag = arguments.getOrNull(NAME_TAG_ARGUMENT)?.let(Component::text)
            onInteract { event -> record(name, event) }
        }

        return "ok"
    }

    private fun createViewer(arguments: List<String>): String {
        val (name, x, y, z) = arguments
        val viewers = arguments.drop(4).mapTo(HashSet()) { uuidOf(it) }

        npcs.viewerNpc(name, location(x, y, z), viewers) {
            nameTag = Component.text(name)
            onInteract { event -> record(name, event) }
        }

        return "ok"
    }

    private fun record(npcName: String, event: NpcInteractEvent) {
        val player = event.player
        val isOwned = server.isOwnedByCurrentRegion(player)

        clicks.add("$npcName ${event.type} ${player.name} owned=$isOwned")
    }

    private fun drainClicks(): String {
        val drained = generateSequence { clicks.poll() }.toList()

        return drained.joinToString(";").ifEmpty { "none" }
    }

    private fun location(x: String, y: String, z: String): NpcLocation {
        val world = server.worlds.first()

        return NpcLocation(
            worldKey = world.key(),
            x = x.toDouble(),
            y = y.toDouble(),
            z = z.toDouble(),
        )
    }

    private fun npc(name: String): Npc = checkNotNull(npcs[name]) { "no npc $name" }

    private fun viewerNpc(name: String): ViewerNpc {
        return checkNotNull(npc(name) as? ViewerNpc) { "no viewer npc $name" }
    }

    private fun uuidOf(playerName: String): UUID = server.onlinePlayer(playerName).uniqueId

    private companion object {
        const val NAME_TAG_ARGUMENT = 7
    }
}

/**
 * The entities behind the NPCs and around them, as the server has them:
 *
 * - `npc-world ids <world> <chunk x> <chunk z>` replies with `<type>=<entity id>` for every
 *   mannequin and text display of the chunk, `none`, or `unloaded`
 * - `npc-world ticket <world> <chunk x> <chunk z> add|remove`
 * - `npc-world teleport-mannequins <world> <chunk x> <chunk z> <target world>` teleports them, as
 *   another plugin would
 * - `npc-world send <player> <world> <x> <y> <z>` teleports the player into that world
 * - `npc-world kept-rotations` replies with `<entity id>:<player>` for every rotation the rotation
 *   bridge keeps, or `none`
 */
@SpringComponent
class NpcWorldProbe(
    private val server: Server,
    private val plugin: Plugin,
    private val dispatchers: PaperDispatchers,
    private val rotationBridge: SurfPaperNmsViewerRotationBridge,
) : ProbeAction {

    override val name = "npc-world"

    override suspend fun run(arguments: List<String>): String {
        val rest = arguments.drop(1)

        return when (val verb = arguments.first()) {
            "ids" -> onChunk(rest) { world, x, z -> ids(world, x, z) }
            "ticket" -> onChunk(rest) { world, x, z ->
                val isChanged = if (rest[3] == "add") {
                    world.addPluginChunkTicket(x, z, plugin)
                } else {
                    world.removePluginChunkTicket(x, z, plugin)
                }

                isChanged.toString()
            }

            "teleport-mannequins" -> teleportMannequins(rest)
            "send" -> send(rest)
            "kept-rotations" -> keptRotations()
            else -> throw IllegalArgumentException("no verb $verb")
        }
    }

    private fun ids(world: World, chunkX: Int, chunkZ: Int): String {
        if (!world.isChunkLoaded(chunkX, chunkZ)) return "unloaded"

        return world.getChunkAt(chunkX, chunkZ).entities
            .filter { it is Mannequin || it is TextDisplay }
            .joinToString(" ") { "${it.type.name.lowercase()}=${it.entityId}" }
            .ifEmpty { "none" }
    }

    private suspend fun teleportMannequins(arguments: List<String>): String {
        val target = world(arguments[3])
        val teleports = onChunk(arguments) { world, x, z ->
            world.getChunkAt(x, z).entities
                .filterIsInstance<Mannequin>()
                .map { mannequin ->
                    val destination = mannequin.location
                    destination.world = target

                    mannequin.teleportAsync(destination)
                }
        }

        return teleports.map { it.await() }.joinToString(" ")
    }

    private suspend fun send(arguments: List<String>): String {
        val (playerName, worldName, x, y, z) = arguments
        val player = server.onlinePlayer(playerName)
        val destination = Location(world(worldName), x.toDouble(), y.toDouble(), z.toDouble())
        val teleport = withContext(dispatchers.entity(player)) {
            player.teleportAsync(destination)
        }

        return teleport.await().toString()
    }

    /**
     * Reads the map of the bridge, which its interface does not expose.
     */
    private fun keptRotations(): String {
        val field = rotationBridge.javaClass.getDeclaredField("rotationsByEntity")
        field.isAccessible = true
        val rotationsByEntity = field.get(rotationBridge) as Map<*, *>

        return rotationsByEntity.entries
            .flatMap { (entityId, rotations) ->
                viewersOf(checkNotNull(rotations)).map { "$entityId:$it" }
            }
            .sorted()
            .joinToString(" ")
            .ifEmpty { "none" }
    }

    private fun viewersOf(entityRotations: Any): List<String> {
        val field = entityRotations.javaClass.getDeclaredField("byViewer")
        field.isAccessible = true
        val byViewer = field.get(entityRotations) as Map<*, *>

        return byViewer.keys.map { server.getPlayer(it as UUID)?.name ?: "offline" }
    }

    private suspend fun <T> onChunk(arguments: List<String>, block: (World, Int, Int) -> T): T {
        val world = world(arguments[0])
        val chunkX = arguments[1].toInt()
        val chunkZ = arguments[2].toInt()

        return withContext(dispatchers.region(world, chunkX, chunkZ)) {
            block(world, chunkX, chunkZ)
        }
    }

    private fun world(name: String): World {
        return checkNotNull(server.getWorld(name)) { "no world $name" }
    }
}
