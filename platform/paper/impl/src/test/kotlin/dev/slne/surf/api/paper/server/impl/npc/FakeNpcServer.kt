package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.npc.impl.ManagedNpc
import dev.slne.surf.api.npc.impl.OwnedNpcs
import dev.slne.surf.api.npc.impl.body.NpcBodies
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler
import io.papermc.paper.threadedregions.scheduler.RegionScheduler
import net.kyori.adventure.key.Key
import org.bukkit.*
import org.bukkit.entity.Entity
import org.bukkit.entity.Mannequin
import org.bukkit.entity.Player
import org.bukkit.entity.TextDisplay
import org.bukkit.plugin.Plugin
import java.util.*

/**
 * Stands in for a server with one world, in which a spawn creates [mannequin] and [nameTag].
 *
 * An entity is valid once it was added to the world and until it is removed. [isRefused] makes the
 * world refuse an entity, as a cancelled spawn event does.
 */
internal class FakeNpcServer : AutoCloseable {
    val worldKey = Key.key("minecraft", "overworld")
    val location = NpcLocation(worldKey, 1.5, 64.0, 17.5)

    val world = mockk<World>(relaxed = true)
    val server = mockk<Server>(relaxed = true)
    val plugin = mockk<Plugin>(relaxed = true)
    val regionScheduler = mockk<RegionScheduler>(relaxed = true)
    val globalScheduler = mockk<GlobalRegionScheduler>(relaxed = true)

    private val valid = HashSet<Entity>()
    private val removed = HashSet<Entity>()
    private val passengers = ArrayList<Entity>()
    private val onlinePlayers = HashMap<UUID, Player>()

    val mannequin = mockk<Mannequin>(relaxed = true)
    val nameTag = mockk<TextDisplay>(relaxed = true)

    var isRefused: (Entity) -> Boolean = { false }
    var duringAdd: () -> Unit = {}

    val platform = PaperNpcPlatform(server, plugin)

    init {
        mockkStatic(Bukkit::class)
        every { Bukkit.getWorld(any<Key>()) } returns null
        every { Bukkit.getWorld(worldKey) } returns world

        every { world.key() } returns NamespacedKey.minecraft("overworld")
        every { world.isChunkLoaded(0, 1) } returns true
        every { server.regionScheduler } returns regionScheduler
        every { server.globalRegionScheduler } returns globalScheduler
        every { server.isStopping } returns false
        every { server.isOwnedByCurrentRegion(any<Entity>()) } returns true
        every { server.getPlayer(any<UUID>()) } answers { onlinePlayers[firstArg()] }
        every { plugin.isEnabled } returns true

        stubEntity(mannequin)
        stubEntity(nameTag)

        every { mannequin.passengers } answers { ArrayList(passengers) }
        every { mannequin.addPassenger(nameTag) } answers { passengers.add(nameTag) }

        every { world.createEntity(any(), Mannequin::class.java) } returns mannequin
        every { world.createEntity(any(), TextDisplay::class.java) } returns nameTag
        every { world.addEntity(any<Entity>()) } answers {
            val added = firstArg<Entity>()
            val entities = if (added === mannequin) listOf(added) + passengers else listOf(added)

            duringAdd()
            removed.removeAll(entities.toSet())
            valid.addAll(entities.filterNot(isRefused))

            added
        }
    }

    fun npc(): ManagedNpc {
        return OwnedNpcs("test", NpcBodies(platform)).globalNpc("guide", location) as ManagedNpc
    }

    fun viewerNpc(viewers: Set<UUID>): ManagedNpc {
        val npcs = OwnedNpcs("test", NpcBodies(platform))

        return npcs.viewerNpc("guide", location, viewers) as ManagedNpc
    }

    /**
     * A new [Player] object, as every join brings one, also for a player who was online before.
     */
    fun join(playerUuid: UUID = UUID.randomUUID()): Player {
        val player = mockk<Player>(relaxed = true)
        every { player.uniqueId } returns playerUuid
        onlinePlayers[playerUuid] = player

        return player
    }

    fun quit(player: Player) {
        onlinePlayers.remove(player.uniqueId)
    }

    fun dismountNameTag() {
        passengers.remove(nameTag)
    }

    fun invalidate(entity: Entity) {
        valid.remove(entity)
    }

    override fun close() {
        unmockkStatic(Bukkit::class)
    }

    private fun stubEntity(entity: Entity) {
        val uuid = UUID.randomUUID()

        every { entity.uniqueId } returns uuid
        every { entity.world } returns world
        every { entity.location } returns Location(world, location.x, location.y, location.z)
        every { entity.scheduler } returns mockk(relaxed = true)
        every { entity.isValid } answers { entity in valid }
        every { entity.isDead } answers { entity in removed }
        every { entity.remove() } answers {
            removed.add(entity)
            valid.remove(entity)
            passengers.remove(entity)
        }
    }
}
