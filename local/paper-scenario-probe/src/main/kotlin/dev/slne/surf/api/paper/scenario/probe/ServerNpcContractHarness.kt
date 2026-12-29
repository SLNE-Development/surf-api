package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.contract.NpcContractHarness
import dev.slne.surf.api.npc.contract.NpcContractPlayer
import dev.slne.surf.api.npc.contract.SeenNpc
import dev.slne.surf.api.npc.impl.NpcEquipmentSlot
import dev.slne.surf.api.npc.impl.NpcHand
import dev.slne.surf.api.paper.npc.toLocation
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.Item
import org.bukkit.Material
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.Mannequin
import org.bukkit.entity.Player
import org.bukkit.entity.TextDisplay
import org.bukkit.event.*
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.event.world.EntitiesUnloadEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.time.Duration
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.floor

/**
 * The contract harness of a real Paper or SurfCanvas server, whose players are bots of the
 * scenario test.
 *
 * Everything a player sends or a client shows goes through [bridge] to the test. The harness is
 * driven from a thread of its own and hands every server call to the thread that owns it.
 *
 * Each case gets an origin of its own along z, so that no case meets a chunk that an earlier one
 * left loaded.
 */
internal class ServerNpcContractHarness(
    private val server: Server,
    private val plugin: Plugin,
    override val npcs: SurfNpcs,
    override val eventBus: SurfEventBus,
    private val bridge: NpcBridge,
    private val caseIndex: Int,
) : NpcContractHarness {

    private val world: World = server.worlds.first()

    override val origin = NpcLocation(
        worldKey = world.key(),
        x = 8.5,
        y = -60.0,
        z = 8.5 + (caseIndex + 1) * CASE_SPACING,
    )

    private val players = ArrayList<BridgedPlayer>()
    private val movedAway = HashMap<BridgedPlayer, NpcLocation>()
    private val tickets = HashSet<ChunkPosition>()
    private val pendingReloads = ConcurrentHashMap<ChunkPosition, PendingReload>()
    private val itemUses = ConcurrentHashMap<UUID, Int>()
    private val listener = HarnessListener()

    init {
        server.pluginManager.registerEvents(listener, plugin)
    }

    override fun createItem(type: Key): Any {
        val material = checkNotNull(Material.matchMaterial(type.asString())) { "No item $type." }

        return ItemStack.of(material)
    }

    override fun newPlayer(): NpcContractPlayer {
        val player = BridgedPlayer("c${caseIndex}p${players.size}")
        players.add(player)

        return player
    }

    override fun runTicks(ticks: Int) {
        if (ticks == 0) return

        val done = CompletableFuture<Unit>()
        server.globalRegionScheduler.runDelayed(plugin, { done.complete(Unit) }, ticks.toLong())
        done.await(SERVER_TIMEOUT)
    }

    override fun isLoaded(location: NpcLocation): Boolean = isLoaded(chunkOf(location))

    override fun load(location: NpcLocation) {
        val chunk = chunkOf(location)

        addTicket(chunk)
        awaitUntil("the load of $chunk") { isLoaded(chunk) }
        bringBack()
    }

    override fun unload(location: NpcLocation) {
        val chunk = chunkOf(location)

        moveAway(chunk)
        removeTicket(chunk)
        awaitUntil("the unload of $chunk", UNLOAD_TIMEOUT) { !isLoaded(chunk) }
    }

    /**
     * Loads the chunk again from the event that unloads its entities, or a number of ticks after
     * it, so that the server cannot finish the unload first.
     */
    override fun reload(location: NpcLocation, ticksUnloaded: Int) {
        val chunk = chunkOf(location)
        val reload = PendingReload(ticksUnloaded)
        pendingReloads[chunk] = reload

        moveAway(chunk)
        removeTicket(chunk)
        reload.ticketAdded.await(UNLOAD_TIMEOUT)
        tickets.add(chunk)
        awaitUntil("the reload of $chunk") { isLoaded(chunk) }
        bringBack()
    }

    override fun removeByOthers(npc: SeenNpc) {
        onRegion(chunkOf(npc.location)) { chunk ->
            val mannequin = world.getChunkAt(chunk.x, chunk.z).entities
                .first { it.entityId == npc.entityId }

            for (passenger in mannequin.passengers) {
                passenger.remove()
            }
            mannequin.remove()
        }
    }

    override fun close() {
        try {
            for (npc in npcs.all) {
                npc.delete()
            }
            runTicks(CLEANUP_TICKS)
            checkNoBodyIsLeft()
        } finally {
            HandlerList.unregisterAll(listener)
            for (player in players) {
                if (player.isOnline) {
                    player.quit()
                }
            }
            for (chunk in tickets.toList()) {
                removeTicket(chunk)
            }
        }
    }

    private fun checkNoBodyIsLeft() {
        for (location in listOf(origin, origin.copy(x = origin.x + FAR_AWAY))) {
            val chunk = chunkOf(location)
            if (!isLoaded(chunk)) continue

            val leftovers = onRegion(chunk) {
                world.getChunkAt(chunk.x, chunk.z).entities.count(::isBodyEntity)
            }
            check(leftovers == 0) { "$leftovers entities of bodies are left in $chunk." }
        }
    }

    private fun isBodyEntity(entity: Entity): Boolean {
        return entity is Mannequin || entity is TextDisplay
    }

    private fun chunkOf(location: NpcLocation): ChunkPosition {
        return ChunkPosition(floor(location.x).toInt() shr 4, floor(location.z).toInt() shr 4)
    }

    private fun isLoaded(chunk: ChunkPosition): Boolean = world.isChunkLoaded(chunk.x, chunk.z)

    private fun addTicket(chunk: ChunkPosition) {
        tickets.add(chunk)
        onRegion(chunk) { world.addPluginChunkTicket(chunk.x, chunk.z, plugin) }
    }

    private fun removeTicket(chunk: ChunkPosition) {
        if (tickets.remove(chunk)) {
            onRegion(chunk) { world.removePluginChunkTicket(chunk.x, chunk.z, plugin) }
        }
    }

    /**
     * Teleports the online players whose view holds [chunk] far away and remembers where they
     * were.
     */
    private fun moveAway(chunk: ChunkPosition) {
        for (player in players) {
            val location = player.location ?: continue
            val playerChunk = chunkOf(location)
            val isNear = abs(playerChunk.x - chunk.x) <= NEAR_CHUNKS &&
                abs(playerChunk.z - chunk.z) <= NEAR_CHUNKS
            if (!player.isOnline || !isNear) continue

            movedAway[player] = location
            player.teleport(location.copy(x = location.x - AWAY))
        }
    }

    private fun bringBack() {
        for ((player, location) in movedAway) {
            player.teleport(location)
        }
        movedAway.clear()
    }

    private fun <T> onRegion(chunk: ChunkPosition, block: (ChunkPosition) -> T): T {
        val result = CompletableFuture<T>()
        server.regionScheduler.execute(plugin, world, chunk.x, chunk.z) {
            result.completeWith { block(chunk) }
        }

        return result.await(SERVER_TIMEOUT)
    }

    private fun <T> CompletableFuture<T>.completeWith(block: () -> T) {
        try {
            complete(block())
        } catch (e: Exception) {
            completeExceptionally(e)
        }
    }

    private fun <T> CompletableFuture<T>.await(timeout: Duration): T {
        return get(timeout.toMillis(), TimeUnit.MILLISECONDS)
    }

    private fun awaitUntil(
        description: String,
        timeout: Duration = SERVER_TIMEOUT,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + timeout.toNanos()

        while (!condition()) {
            check(System.nanoTime() < deadline) { "Waited in vain for $description." }
            Thread.sleep(POLL_MILLIS)
        }
    }

    private inner class BridgedPlayer(private val name: String) : NpcContractPlayer {

        override val uuid: UUID = UUID.nameUUIDFromBytes("OfflinePlayer:$name".toByteArray())

        /**
         * Where the player joined or was last teleported to, `null` before the first join.
         */
        var location: NpcLocation? = null
            private set

        var isOnline = false
            private set

        private val heldHands = EnumSet.noneOf(NpcHand::class.java)

        override val seenNpcs: List<SeenNpc>
            get() = view().first

        override val strayNameTags: Int
            get() = view().second

        override val itemUses: Int
            get() = this@ServerNpcContractHarness.itemUses[uuid] ?: 0

        override fun join(location: NpcLocation) {
            bridge.request("join", name)
            awaitUntil("the join of $name") { server.getPlayer(uuid) != null }
            isOnline = true
            teleport(location)
        }

        override fun quit() {
            bridge.request("quit", name)
            awaitUntil("the quit of $name") { server.getPlayer(uuid) == null }
            isOnline = false
        }

        override fun teleport(location: NpcLocation) {
            val target = checkNotNull(location.toLocation()) { "No world ${location.worldKey}." }
            val teleport = onPlayer { player -> player.teleportAsync(target) }
            check(teleport.await(SERVER_TIMEOUT)) { "The teleport of $name was cancelled." }

            bridge.request("await-position", name, location.x, location.y, location.z)
            this.location = location
        }

        override fun hold(hand: NpcHand, type: Key) {
            val slot = if (hand == NpcHand.MAIN_HAND) EquipmentSlot.HAND else EquipmentSlot.OFF_HAND
            val item = createItem(type) as ItemStack

            onPlayer { player -> player.inventory.setItem(slot, item) }
            heldHands.add(hand)
        }

        override fun useItem(hand: NpcHand) {
            bridge.request("use", name, hand)
        }

        override fun click(npc: SeenNpc, type: NpcInteractionType) {
            bridge.request("click", name, npc.entityId, type, heldHands.joinToString(","))
        }

        private fun <T> onPlayer(block: (Player) -> T): T {
            val player = checkNotNull(server.getPlayer(uuid)) { "$name is not online." }
            val result = CompletableFuture<T>()

            player.scheduler.run(
                plugin,
                { result.completeWith { block(player) } },
                { result.completeExceptionally(IllegalStateException("$name left.")) },
            )

            return result.await(SERVER_TIMEOUT)
        }

        private fun view(): Pair<List<SeenNpc>, Int> {
            if (!isOnline) return emptyList<SeenNpc>() to 0

            val fields = bridge.request("view", name).iterator()
            val strayNameTags = fields.next().toInt()
            val npcs = List(fields.next().toInt()) { readNpc(fields) }

            return npcs to strayNameTags
        }

        private fun readNpc(fields: Iterator<String>): SeenNpc {
            val entityId = fields.next().toInt()
            val location = NpcLocation(
                worldKey = Key.key(fields.next()),
                x = fields.next().toDouble(),
                y = fields.next().toDouble(),
                z = fields.next().toDouble(),
                yaw = fields.next().toFloat(),
                pitch = fields.next().toFloat(),
            )
            val nameTag = fields.next()
                .takeIf { it.isNotEmpty() }
                ?.let(GsonComponentSerializer.gson()::deserialize)
            val hasNameTagBackground = fields.next().toBoolean()
            val textures = fields.next()
            val signature = fields.next()
            val shownSkinParts = fields.next().toInt()
            val pose = NpcPose.valueOf(fields.next())
            val scale = fields.next().toDouble()
            val equipment = fields.next().entries().associate { entry ->
                val (slot, itemId) = entry.split(':')

                NpcEquipmentSlot.valueOf(slot) to itemKey(itemId.toInt())
            }
            val animations = fields.next().entries().map(NpcAnimation::valueOf)

            return SeenNpc(
                entityId = entityId,
                location = location,
                nameTag = nameTag,
                hasNameTagBackground = hasNameTagBackground,
                skin = textures.takeIf { it.isNotEmpty() }
                    ?.let { NpcSkin(value = it, signature = signature.ifEmpty { null }) },
                hiddenSkinParts = NpcSkinPart.entries
                    .filterTo(EnumSet.noneOf(NpcSkinPart::class.java)) { part ->
                        shownSkinParts and (1 shl part.ordinal) == 0
                    },
                pose = pose,
                scale = scale,
                equipment = equipment,
                animations = animations,
            )
        }

        private fun String.entries(): List<String> = split(',').filter { it.isNotEmpty() }

        private fun itemKey(itemId: Int): Key {
            return Key.key(BuiltInRegistries.ITEM.getKey(Item.byId(itemId)).toString())
        }
    }

    private inner class HarnessListener : Listener {

        @EventHandler(priority = EventPriority.MONITOR)
        fun onInteract(event: PlayerInteractEvent) {
            if (event.item == null || event.useItemInHand() == Event.Result.DENY) return

            itemUses.merge(event.player.uniqueId, 1, Int::plus)
        }

        @EventHandler(priority = EventPriority.MONITOR)
        fun onEntitiesUnload(event: EntitiesUnloadEvent) {
            if (event.world != world) return

            val chunk = ChunkPosition(event.chunk.x, event.chunk.z)
            val reload = pendingReloads.remove(chunk) ?: return

            val addTicket = {
                world.addPluginChunkTicket(chunk.x, chunk.z, plugin)
                reload.ticketAdded.complete(Unit)
            }

            if (reload.ticksUnloaded == 0) {
                addTicket()
            } else {
                server.regionScheduler.runDelayed(
                    plugin,
                    world,
                    chunk.x,
                    chunk.z,
                    { addTicket() },
                    reload.ticksUnloaded.toLong(),
                )
            }
        }
    }

    private data class ChunkPosition(val x: Int, val z: Int)

    private class PendingReload(val ticksUnloaded: Int) {
        val ticketAdded = CompletableFuture<Unit>()
    }

    private companion object {
        /**
         * How far apart the origins of two cases are along z, in blocks.
         */
        const val CASE_SPACING = 1024

        /**
         * The offset along x of the second location the contract uses.
         */
        const val FAR_AWAY = 4096.0

        /**
         * How far a player is moved along x so that the server unloads a chunk, in blocks.
         */
        const val AWAY = 2048.0

        /**
         * How many chunks around a player keep a chunk loaded on the test server.
         */
        const val NEAR_CHUNKS = 8

        const val CLEANUP_TICKS = 5
        const val POLL_MILLIS = 20L

        val SERVER_TIMEOUT: Duration = Duration.ofSeconds(20)

        /**
         * Longer than the delay with which Paper unloads a chunk that nothing holds.
         */
        val UNLOAD_TIMEOUT: Duration = Duration.ofSeconds(45)
    }
}
