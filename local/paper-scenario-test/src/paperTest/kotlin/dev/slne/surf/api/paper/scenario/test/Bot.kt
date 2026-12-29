package dev.slne.surf.api.paper.scenario.test

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import org.cloudburstmc.math.vector.Vector3d
import org.cloudburstmc.math.vector.Vector3i
import org.geysermc.mcprotocollib.network.Session
import org.geysermc.mcprotocollib.network.event.session.DisconnectedEvent
import org.geysermc.mcprotocollib.network.event.session.SessionAdapter
import org.geysermc.mcprotocollib.network.factory.ClientNetworkSessionFactory
import org.geysermc.mcprotocollib.network.packet.Packet
import org.geysermc.mcprotocollib.protocol.MinecraftProtocol
import org.geysermc.mcprotocollib.protocol.data.game.ClientCommand
import org.geysermc.mcprotocollib.protocol.data.game.entity.`object`.Direction
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.Hand
import org.geysermc.mcprotocollib.protocol.data.game.entity.type.EntityType
import org.geysermc.mcprotocollib.protocol.data.game.inventory.ClickItemAction
import org.geysermc.mcprotocollib.protocol.data.game.inventory.ContainerActionType
import org.geysermc.mcprotocollib.protocol.data.game.inventory.ContainerType
import org.geysermc.mcprotocollib.protocol.data.game.item.HashedStack
import org.geysermc.mcprotocollib.protocol.data.game.item.ItemStack
import org.geysermc.mcprotocollib.protocol.data.game.item.component.DataComponentTypes
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.*
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundAddEntityPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundRemoveEntitiesPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundSetEntityDataPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundPlayerCombatKillPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.player.ClientboundPlayerPositionPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerClosePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetContentPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundContainerSetSlotPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.inventory.ClientboundOpenScreenPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundChunkBatchFinishedPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundSetTimePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.scoreboard.*
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundClientCommandPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundCommandSuggestionPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundPlayerLoadedPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.ServerboundContainerClickPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.inventory.ServerboundContainerClosePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.level.ServerboundAcceptTeleportationPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.level.ServerboundChunkBatchReceivedPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.*
import org.junit.jupiter.api.Assertions
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.floor

/**
 * A player connection that a scenario test drives, built on MCProtocolLib.
 *
 * The bot joins an offline-mode server under [name], answers what the server requires of a client
 * (keep-alives, teleport confirmations, chunk batch acknowledgements, the loaded signal after
 * spawning and respawning) and sends the actions a test asks for. It tracks what it needs to build
 * its packets: the open container and the state id of each container. It also records what the
 * server shows the client and the server cannot report itself: the lore of the items in its own
 * inventory menu, the entities spawned and removed for it, and in [clientWorld] the NPCs a client
 * would show.
 *
 * What the bot believes about the server's state is no evidence: tests read that state through
 * the probe. The recordings are evidence only of the packets the server sent.
 *
 * Packets arrive on MCProtocolLib's threads; the tracked state is safe to read from the test
 * thread.
 */
class Bot private constructor(val name: String, port: Int) : AutoCloseable {

    private val session = ClientNetworkSessionFactory.factory()
        .setAddress(HOST, port)
        .setProtocol(MinecraftProtocol(name))
        .create()

    private val stateIds = ConcurrentHashMap<Int, Int>()
    private val sequence = AtomicInteger()

    /**
     * The lore lines as plain text of each non-empty slot of the inventory menu.
     */
    private val inventoryLore = ConcurrentHashMap<Int, List<String>>()

    private val entitySpawns = CopyOnWriteArrayList<EntitySpawn>()
    private val removedEntityIds = ConcurrentHashMap.newKeySet<Int>()

    /**
     * What the feature tour and the command tests read, in the order it arrived: scoreboard and
     * sidebar packets, entity metadata, dialogs, the world clock, system messages, command trees
     * and suggestions. Empty until [packetMark] was called.
     */
    private val recording = PacketRecording()

    /**
     * Every packet about another entity, unbundled, from the first one on.
     */
    private val entityRecording = PacketRecording()

    /**
     * The entities and chunks a client would hold now.
     */
    internal val clientWorld = ClientWorld()

    @Volatile
    private var openContainer: OpenContainer? = null

    @Volatile
    private var awaitingLoaded = false

    @Volatile
    private var isSpawned = false

    @Volatile
    private var isDead = false

    @Volatile
    private var disconnectReason: String? = null

    /**
     * `true` while the connection is open.
     */
    val isConnected: Boolean get() = session.isConnected

    init {
        entityRecording.start()
        session.addListener(PacketHandler())
    }

    /**
     * Switches the selected hotbar slot, 0 to 8.
     */
    fun selectHotbarSlot(slot: Int) {
        session.send(ServerboundSetCarriedItemPacket(slot))
    }

    /**
     * Asks the server for the command suggestions of [text].
     */
    fun requestSuggestions(id: Int, text: String) {
        session.send(ServerboundCommandSuggestionPacket(id, text))
    }

    /**
     * Right-clicks the top face of the block at the position with the main hand, which opens a
     * chest or a crafting table there.
     */
    fun useBlock(position: BlockPosition) {
        session.send(
            ServerboundUseItemOnPacket(
                Vector3i.from(position.x, position.y, position.z),
                Direction.UP,
                Hand.MAIN_HAND,
                HALF_BLOCK,
                FULL_BLOCK,
                HALF_BLOCK,
                false,
                false,
                sequence.incrementAndGet(),
            ),
        )
    }

    /**
     * Left-clicks the entity with [entityId], as a client does: an attack and a swing.
     */
    fun attack(entityId: Int) {
        session.send(ServerboundAttackPacket(entityId))
        session.send(ServerboundPunchPacket.INSTANCE)
    }

    /**
     * Right-clicks the entity with [entityId] with [hand]. A client that holds an item in that
     * hand uses it afterwards, which [useItem] does.
     */
    fun interact(entityId: Int, hand: Hand) {
        session.send(ServerboundInteractPacket(entityId, hand, INTERACTION_POINT, false))
    }

    /**
     * Right-clicks into the air with [hand], looking where the server last turned the bot.
     */
    fun useItem(hand: Hand) {
        session.send(
            ServerboundUseItemPacket(
                hand,
                sequence.incrementAndGet(),
                clientWorld.yaw,
                clientWorld.pitch,
            ),
        )
    }

    /**
     * Waits until the bot stands at the position with the chunks around it.
     */
    fun awaitPosition(x: Double, y: Double, z: Double) {
        awaitCondition("to stand at $x $y $z with its chunks") { clientWorld.isAt(x, y, z) }
    }

    /**
     * The position after the latest packet about an entity, for [entityPackets].
     */
    fun entityMark(): Int = entityRecording.mark()

    /**
     * The packets about other entities that arrived at or after position [from], unbundled.
     */
    fun entityPackets(from: Int = 0): List<Packet> = entityRecording.since(from)

    /**
     * Waits until the server opened a container for the bot, and returns its type.
     */
    fun awaitOpenContainer(): ContainerType {
        awaitCondition("the server to open a container") { openContainer != null }

        return checkNotNull(openContainer).type
    }

    /**
     * Left-clicks [slot] of the open container, or of the player's own inventory when none is
     * open, as a click without modifier keys does.
     *
     * The click carries no prediction of the result; the server applies it and sends the true
     * contents back.
     */
    fun click(slot: Int) {
        val containerId = openContainer?.id ?: PLAYER_INVENTORY

        session.send(
            ServerboundContainerClickPacket(
                containerId,
                stateIds[containerId] ?: 0,
                slot,
                ContainerActionType.CLICK_ITEM,
                ClickItemAction.LEFT_CLICK,
                null,
                emptyMap<Int, HashedStack>(),
            ),
        )
    }

    /**
     * Closes the open container, as pressing escape does.
     */
    fun closeContainer() {
        val container = openContainer ?: return

        openContainer = null
        session.send(ServerboundContainerClosePacket(container.id))
    }

    /**
     * Closes the screen of the player's own inventory, as pressing escape in it does.
     */
    fun closeOwnInventory() {
        session.send(ServerboundContainerClosePacket(PLAYER_INVENTORY))
    }

    /**
     * Waits until the server sent an item for [slot] of the bot's inventory menu, and returns the
     * lore the client is shown for it, one plain-text entry per line.
     *
     * @param slot a slot of the inventory menu, where the hotbar is 36 to 44
     */
    fun awaitInventoryLore(slot: Int): List<String> {
        awaitCondition("an item in inventory menu slot $slot") { inventoryLore.containsKey(slot) }

        return inventoryLore.getValue(slot)
    }

    /**
     * The entities of [type] the server spawned for the bot so far, in the order of their spawn
     * packets, including those it removed again.
     */
    fun entitySpawns(type: EntityType): List<EntitySpawn> {
        return entitySpawns.filter { spawn -> spawn.type == type }
    }

    /**
     * Waits until the server spawned an entity of [type] that matches [predicate] for the bot, and
     * returns its first spawn.
     */
    fun awaitEntitySpawn(
        type: EntityType,
        description: String,
        predicate: (EntitySpawn) -> Boolean,
    ): EntitySpawn {
        awaitCondition("the spawn of $description") {
            entitySpawns(type).any(predicate)
        }

        return entitySpawns(type).first(predicate)
    }

    /**
     * Waits until the server removed the entity with [entityId] for the bot.
     */
    fun awaitEntityRemoved(entityId: Int) {
        awaitCondition("the removal of entity $entityId") { entityId in removedEntityIds }
    }

    /**
     * The position after the latest recorded packet, for waits that must only see what follows.
     *
     * The first call starts the recording: the bot keeps no packet that arrived before it.
     */
    fun packetMark(): Int {
        recording.start()

        return recording.mark()
    }

    /**
     * The recorded packets of [type] that arrived at or after position [from] of the recording.
     */
    fun <P : Packet> packets(type: Class<P>, from: Int = 0): List<P> {
        return recording.since(from).filterIsInstance(type)
    }

    /**
     * Waits until a recorded packet of [type] at or after position [from] matches [predicate], and
     * returns the first one.
     *
     * @param description what the packet says, completing "the server to send ..."
     */
    fun <P : Packet> awaitPacket(
        type: Class<P>,
        description: String,
        from: Int = 0,
        predicate: (P) -> Boolean = { true },
    ): P {
        var match: P? = null

        awaitCondition("the server to send $description") {
            match = packets(type, from).firstOrNull(predicate)
            match != null
        }

        return checkNotNull(match)
    }

    /**
     * Sends [packet] to the server as it is.
     */
    fun send(packet: Packet) {
        session.send(packet)
    }

    /**
     * Waits until the server told the bot that it died.
     */
    fun awaitDeath() {
        awaitCondition("the server to report the bot's death") { isDead }
    }

    /**
     * Presses the respawn button and waits until the bot spawned again.
     */
    fun respawn() {
        isSpawned = false
        session.send(ServerboundClientCommandPacket(ClientCommand.PERFORM_RESPAWN))
        awaitCondition("the bot to respawn") { isSpawned && !isDead }
    }

    /**
     * Closes the connection, as quitting the game does.
     */
    fun disconnect() {
        session.disconnect("Disconnected by the scenario test")
        awaitCondition("the connection to close") { !session.isConnected }
    }

    /**
     * Waits until the server closed the connection, for example because it stopped or died.
     */
    fun awaitDisconnected(timeout: Duration = WAIT_TIMEOUT) {
        awaitCondition("the server to close the connection", timeout) { !session.isConnected }
    }

    override fun close() {
        if (session.isConnected) {
            session.disconnect("Closed by the scenario test")
        }
    }

    private fun connect(timeout: Duration) {
        session.connect(true)
        awaitCondition("the bot to spawn", timeout) { isSpawned }
    }

    private fun awaitCondition(
        description: String,
        timeout: Duration = WAIT_TIMEOUT,
        condition: () -> Boolean,
    ) {
        val deadline = System.nanoTime() + timeout.toNanos()

        while (System.nanoTime() < deadline) {
            if (condition()) return

            if (!session.isConnected && disconnectReason != null) {
                Assertions.fail<Unit>(
                    "Bot $name was disconnected while waiting for $description: " +
                        disconnectReason,
                )
            }

            Thread.sleep(POLL.toMillis())
        }

        Assertions.fail<Unit>("Bot $name waited ${timeout.toSeconds()}s for $description.")
    }

    /**
     * Answers the server and records what the bot's next packets need.
     */
    private inner class PacketHandler : SessionAdapter() {

        override fun packetReceived(session: Session, packet: Packet) {
            clientWorld.receive(packet)
            recordEntityPacket(packet)

            when (packet) {
                is ClientboundLoginPacket, is ClientboundRespawnPacket -> awaitingLoaded = true
                is ClientboundPlayerPositionPacket -> acceptTeleport(session, packet)
                is ClientboundChunkBatchFinishedPacket -> {
                    session.send(ServerboundChunkBatchReceivedPacket(CHUNKS_PER_TICK))
                }

                is ClientboundOpenScreenPacket -> {
                    openContainer = OpenContainer(packet.containerId, packet.type)
                }

                is ClientboundContainerSetContentPacket -> {
                    stateIds[packet.containerId] = packet.stateId
                    recordContents(packet)
                }

                is ClientboundContainerSetSlotPacket -> {
                    stateIds[packet.containerId] = packet.stateId

                    if (packet.containerId == PLAYER_INVENTORY) {
                        recordLore(packet.slot, packet.item)
                    }
                }

                is ClientboundContainerClosePacket -> openContainer = null
                is ClientboundPlayerCombatKillPacket -> isDead = true
                is ClientboundAddEntityPacket -> {
                    entitySpawns += EntitySpawn(
                        packet.entityId,
                        packet.type,
                        packet.x,
                        packet.y,
                        packet.z,
                    )
                }

                is ClientboundRemoveEntitiesPacket -> {
                    for (entityId in packet.entityIds) {
                        removedEntityIds += entityId
                    }
                }

                is ClientboundCommandSuggestionsPacket,
                is ClientboundCommandsPacket,
                is ClientboundResetScorePacket,
                is ClientboundSetDisplayObjectivePacket,
                is ClientboundSetEntityDataPacket,
                is ClientboundSetObjectivePacket,
                is ClientboundSetPlayerTeamPacket,
                is ClientboundSetScorePacket,
                is ClientboundSetTimePacket,
                is ClientboundShowDialogGamePacket,
                is ClientboundSystemChatPacket,
                -> recording.add(packet)
            }
        }

        private fun recordEntityPacket(packet: Packet) {
            if (packet is ClientboundBundlePacket) {
                for (bundled in packet.packets) {
                    recordEntityPacket(bundled)
                }
            } else if (".clientbound.entity." in packet.javaClass.name) {
                entityRecording.add(packet)
            }
        }

        private fun recordContents(packet: ClientboundContainerSetContentPacket) {
            if (packet.containerId != PLAYER_INVENTORY) return

            for ((slot, item) in packet.items.withIndex()) {
                recordLore(slot, item)
            }
        }

        private fun recordLore(slot: Int, item: ItemStack?) {
            if (item == null || item.amount <= 0) {
                inventoryLore.remove(slot)
                return
            }

            val lore = item.dataComponentsPatch
                ?.get(DataComponentTypes.LORE)
                .orEmpty()

            inventoryLore[slot] = lore.map(PlainTextComponentSerializer.plainText()::serialize)
        }

        override fun disconnected(event: DisconnectedEvent) {
            disconnectReason = "${event.reason}" + (event.cause?.let { " ($it)" } ?: "")
        }

        /**
         * Confirms a teleport, and signals after the first position of a spawn that the client
         * finished loading, which the server waits for before the player counts as spawned.
         */
        private fun acceptTeleport(session: Session, packet: ClientboundPlayerPositionPacket) {
            val position = packet.position

            session.send(
                ServerboundAcceptTeleportationPacket(
                    packet.id,
                    position.x,
                    position.y,
                    position.z,
                    packet.yRot,
                    packet.xRot,
                ),
            )

            if (awaitingLoaded) {
                awaitingLoaded = false
                session.send(ServerboundPlayerLoadedPacket.INSTANCE)
                isDead = false
                isSpawned = true
            }
        }
    }

    private class OpenContainer(val id: Int, val type: ContainerType)

    companion object {

        private const val HOST = "127.0.0.1"

        /**
         * The container id of the player's own inventory, which is open whenever no other
         * container is.
         */
        private const val PLAYER_INVENTORY = 0

        private const val HALF_BLOCK = 0.5f

        private const val FULL_BLOCK = 1.0f

        /**
         * Where on an entity a right click lands, relative to its feet.
         */
        private val INTERACTION_POINT = Vector3d.from(0.0, 1.0, -0.3)

        /**
         * What a vanilla client asks for once it has caught up.
         */
        private const val CHUNKS_PER_TICK = 20f

        private val WAIT_TIMEOUT: Duration = Duration.ofSeconds(15)

        private val CONNECT_TIMEOUT: Duration = Duration.ofSeconds(30)

        private val POLL: Duration = Duration.ofMillis(50)

        /**
         * Joins the server on [port] as [name] and waits until the player spawned.
         *
         * @param name a valid player name: 3 to 16 letters, digits or underscores
         */
        fun connect(name: String, port: Int): Bot {
            val bot = Bot(name, port)
            bot.connect(CONNECT_TIMEOUT)

            return bot
        }
    }
}

/**
 * A block position in the world.
 */
data class BlockPosition(val x: Int, val y: Int, val z: Int) {

    val chunkX: Int get() = x shr CHUNK_SHIFT

    val chunkZ: Int get() = z shr CHUNK_SHIFT

    private companion object {
        const val CHUNK_SHIFT = 4
    }
}

/**
 * An entity the server spawned for a bot, at the position of its spawn packet.
 */
data class EntitySpawn(
    val entityId: Int,
    val type: EntityType,
    val x: Double,
    val y: Double,
    val z: Double,
) {

    val blockPosition: BlockPosition
        get() = BlockPosition(floor(x).toInt(), floor(y).toInt(), floor(z).toInt())
}
