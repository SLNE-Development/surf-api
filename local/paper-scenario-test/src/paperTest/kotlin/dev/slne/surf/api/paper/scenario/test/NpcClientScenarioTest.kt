package dev.slne.surf.api.paper.scenario.test

import org.geysermc.mcprotocollib.network.packet.Packet
import org.geysermc.mcprotocollib.protocol.data.game.entity.player.Hand
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundEntityPositionSyncPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundMoveEntityPosRotPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundMoveEntityRotPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundRotateHeadPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundClientTickEndPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.player.ServerboundMovePlayerPosPacket
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.*

/**
 * The packets that clients get from NPCs, beyond what the NPC contract shows: who gets none at
 * all, who gets a rotation when, and what a viewer sees after a death, a world change and a body
 * that another plugin moved away.
 *
 * Every NPC stands at [NPC_X], [NPC_Z] in the chunk at the origin and is deleted after its test.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NpcClientScenarioTest {

    private lateinit var scenario: ScenarioServer

    private val probe get() = scenario.probe

    private val createdNpcs = ArrayList<String>()
    private val joinedBots = ArrayList<Bot>()

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
    }

    @AfterEach
    fun removeNpcsAndBots() {
        for (name in createdNpcs) {
            probe.request("npc", "delete", name)
        }
        createdNpcs.clear()

        for (bot in joinedBots) {
            bot.close()
        }
        joinedBots.clear()
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a player who is not a viewer gets no packet about either entity`() {
        val viewer = join("Watcher", x = 8, z = 11)
        val stranger = join("Stranger", x = 11, z = 8)
        val mark = stranger.entityMark()

        viewerNpc("guide", "Watcher")
        viewer.awaitMannequin(NPC_X, NPC_Z)
        val ids = serverEntityIds()
        assertEquals(2, ids.size, "A mannequin and its name tag: $ids")
        Thread.sleep(SETTLE_MILLIS)
        delete("guide")
        Thread.sleep(SETTLE_MILLIS)

        assertTrue(viewer.entityPackets().any { it.concerns(ids) }, "The viewer got them")
        val seen = stranger.entityPackets(mark).filter { it.concerns(ids) }
        assertEquals(emptyList<Packet>(), seen)
    }

    @Test
    fun `each mouse button clicks once on the player's thread without using the item`() {
        val bot = join("Clicker", x = 8, z = 11)
        probe.give("Clicker", slot = 0, material = "ENDER_PEARL", amount = 8)
        globalNpc("keeper", type = "FIXED", nameTag = "keeper")
        val npc = bot.awaitMannequin(NPC_X, NPC_Z)
        probe.request("npc", "clicks")

        bot.attack(npc.entityId)
        assertEquals("keeper LEFT_CLICK Clicker owned=true", probe.awaitClicks())

        bot.interact(npc.entityId, Hand.MAIN_HAND)
        bot.useItem(Hand.MAIN_HAND)
        bot.interact(npc.entityId, Hand.OFF_HAND)
        assertEquals("keeper RIGHT_CLICK Clicker owned=true", probe.awaitClicks())

        Thread.sleep(SETTLE_MILLIS)
        assertEquals("none", probe.request("npc", "clicks"))
        assertEquals("ENDER_PEARL:8", probe.inventory("Clicker").slots[0])
    }

    @Test
    fun `a movement turns the npc for the mover alone, and a third player changes nothing`() {
        val south = join("South", x = 8, z = 11)
        val east = join("East", x = 11, z = 8)
        globalNpc("turner", type = "PER_PLAYER", nameTag = "turner")
        val npc = south.awaitAngle(NPC_X, NPC_Z, yaw = 0f)
        east.awaitAngle(NPC_X, NPC_Z, yaw = -90f)
        Thread.sleep(SETTLE_MILLIS)

        var southMark = south.entityMark()
        var eastMark = east.entityMark()
        south.send(ServerboundMovePlayerPosPacket(true, false, 5.5, -60.0, 8.5))
        south.send(ServerboundClientTickEndPacket.INSTANCE)
        south.awaitAngle(NPC_X, NPC_Z, yaw = 90f)
        Thread.sleep(SETTLE_MILLIS)

        val toMover = rotations(south, npc.entityId, southMark)
        assertEquals(
            listOf(
                ClientboundRotateHeadPacket::class.java,
                ClientboundMoveEntityRotPacket::class.java,
            ),
            toMover.map { it.javaClass },
        )
        assertEquals(emptyList<Packet>(), rotations(east, npc.entityId, eastMark))

        southMark = south.entityMark()
        eastMark = east.entityMark()
        val north = join("North", x = 8, z = 5)
        north.awaitAngle(NPC_X, NPC_Z, yaw = 180f)
        Thread.sleep(SETTLE_MILLIS)

        assertEquals(emptyList<Packet>(), rotations(south, npc.entityId, southMark))
        assertEquals(emptyList<Packet>(), rotations(east, npc.entityId, eastMark))
        south.awaitAngle(NPC_X, NPC_Z, yaw = 90f)
        east.awaitAngle(NPC_X, NPC_Z, yaw = -90f)
        assertSyncsCarry(south, npc.entityId, southMark, yaw = 90f)
        assertSyncsCarry(east, npc.entityId, eastMark, yaw = -90f)
    }

    @Test
    fun `a viewer sees the npc once after a death and respawn`() {
        val bot = join("Mortal", x = 8, z = 11)
        viewerNpc("grave", "Mortal")
        bot.awaitMannequin(NPC_X, NPC_Z)

        probe.kill("Mortal")
        bot.awaitDeath()
        bot.respawn()
        probe.teleport("Mortal", BlockPosition(8, -60, 11))

        assertOneBody(bot)
    }

    @Test
    fun `a viewer sees the npc once after a change to another world and back`() {
        val bot = join("Traveller", x = 8, z = 11)
        probe.request("game-mode", "Traveller", "CREATIVE")
        viewerNpc("home", "Traveller")
        bot.awaitMannequin(NPC_X, NPC_Z)

        probe.request("npc-world", "send", "Traveller", "world_nether", 8.5, 80, 8.5)
        bot.awaitPosition(8.5, 80.0, 8.5)
        Thread.sleep(SETTLE_MILLIS)
        assertEquals(emptyList<SeenMannequin>(), bot.clientWorld.npcs().mannequins)

        probe.request("npc-world", "send", "Traveller", "world", 8.5, -60, 11.5)
        bot.awaitPosition(8.5, -60.0, 11.5)

        assertOneBody(bot)
    }

    /**
     * A change of world gives the mannequin another entity id, under which the rotation bridge
     * must not keep the angles of before.
     */
    @Test
    fun `a body that another plugin moves to another world leaves no angle behind`() {
        val bot = join("Stayer", x = 8, z = 11)
        globalNpc("drifter", type = "PER_PLAYER")
        val before = bot.awaitAngle(NPC_X, NPC_Z, yaw = 0f)
        assertEquals("${before.entityId}:Stayer", probe.request("npc-world", "kept-rotations"))

        probe.request("npc-world", "teleport-mannequins", "world", 0, 0, "world_nether")

        val after = bot.awaitMannequin(NPC_X, NPC_Z, "a new body") {
            it.entityId != before.entityId
        }
        bot.awaitAngle(NPC_X, NPC_Z, yaw = 0f)
        assertEquals("${after.entityId}:Stayer", probe.request("npc-world", "kept-rotations"))
        assertEquals(emptyList<String>(), scenario.server.errorLines())
    }

    private fun join(name: String, x: Int, z: Int): Bot {
        val bot = scenario.connect(name)
        joinedBots.add(bot)
        probe.teleport(name, BlockPosition(x, -60, z))
        bot.awaitPosition(x + 0.5, -60.0, z + 0.5)

        return bot
    }

    private fun globalNpc(name: String, type: String, nameTag: String? = null) {
        val arguments: List<Any> = listOfNotNull(name, NPC_X, -60, NPC_Z, 45, 10, type, nameTag)

        probe.request("npc", "global", *arguments.toTypedArray())
        createdNpcs.add(name)
    }

    private fun viewerNpc(name: String, viewer: String) {
        probe.request("npc", "viewer", name, NPC_X, -60, NPC_Z, viewer)
        createdNpcs.add(name)
    }

    private fun delete(name: String) {
        probe.request("npc", "delete", name)
        createdNpcs.remove(name)
    }

    /**
     * The ids of the mannequins and text displays the server has in the chunk of the NPCs.
     */
    private fun serverEntityIds(): Set<Int> {
        return probe.request("npc-world", "ids", "world", 0, 0)
            .split(' ')
            .mapTo(HashSet()) { it.substringAfter('=').toInt() }
    }

    private fun assertOneBody(bot: Bot) {
        bot.awaitMannequin(NPC_X, NPC_Z)
        Thread.sleep(SETTLE_MILLIS)

        val view = bot.clientWorld.npcs()
        val shownIds = view.mannequins.map { it.entityId }
        assertEquals(1, shownIds.size, "The bot sees the mannequins $shownIds")
        assertTrue(shownIds.single() in serverEntityIds(), "A body that the server removed")
        assertEquals(0, view.strayNameTags, "Name tags without a mannequin")
    }

    /**
     * The packets after [mark] that turn the entity, without the position syncs.
     */
    private fun rotations(bot: Bot, entityId: Int, mark: Int): List<Packet> {
        return bot.entityPackets(mark).filter { packet ->
            val isRotation = packet is ClientboundRotateHeadPacket ||
                packet is ClientboundMoveEntityRotPacket ||
                packet is ClientboundMoveEntityPosRotPacket

            isRotation && packet.concerns(setOf(entityId))
        }
    }

    private fun assertSyncsCarry(bot: Bot, entityId: Int, mark: Int, yaw: Float) {
        val syncs = bot.entityPackets(mark)
            .filterIsInstance<ClientboundEntityPositionSyncPacket>()
            .filter { it.id == entityId }

        assertFalse(syncs.isEmpty(), "The arrival of a player sends ${bot.name} a position sync")
        assertTrue(syncs.all { isSameAngle(it.yRot, yaw) }, "$syncs")
    }

    private companion object {
        const val NPC_X = 8.5
        const val NPC_Z = 8.5
        const val SETTLE_MILLIS = 1_500L
    }
}
