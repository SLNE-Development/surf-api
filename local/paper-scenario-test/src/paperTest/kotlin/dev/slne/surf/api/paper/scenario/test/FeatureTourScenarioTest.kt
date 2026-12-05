package dev.slne.surf.api.paper.scenario.test

import org.geysermc.mcprotocollib.protocol.data.game.entity.metadata.type.ByteEntityMetadata
import org.geysermc.mcprotocollib.protocol.data.game.entity.type.EntityType
import org.geysermc.mcprotocollib.protocol.data.game.scoreboard.ObjectiveAction
import org.geysermc.mcprotocollib.protocol.data.game.scoreboard.ScoreboardPosition
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundShowDialogGamePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundSystemChatPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.entity.ClientboundSetEntityDataPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.level.ClientboundSetTimePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.scoreboard.ClientboundSetDisplayObjectivePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.scoreboard.ClientboundSetObjectivePacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.scoreboard.ClientboundSetPlayerTeamPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.scoreboard.ClientboundSetScorePacket
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import org.junit.jupiter.api.extension.ExtendWith

/**
 * Drives the Paper feature APIs that the other scenarios leave out against a real server with a
 * bot online, and reads what the bot received and what the server logged.
 *
 * Each test is one tour step with a bot of its own. A step fails when the bot did not observe the
 * result the feature promises, when a probe action failed, and when the console logged an `ERROR`,
 * a stack frame, an unhandled exception or a thread-ownership message while it ran; the last test
 * reads the lines that no step ran in.
 *
 * Run on the Paper jar and on the SurfCanvas jar; the tour prints which jar it runs.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
@ExtendWith(TourReport::class)
class FeatureTourScenarioTest {

    private lateinit var scenario: ScenarioServer

    private lateinit var log: TourLog

    private val probe get() = scenario.probe

    private val world get() = scenario.worldName

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
        log = TourLog(scenario.server)

        TourReport.begin(
            scenario.server.directory.path,
            FeatureTourScenarioTest::class.java.simpleName,
            scenario.server.directory.serverJarName,
        )
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            log.saveConsole("${scenario.server.directory.serverJarName}-feature-tour")
            scenario.close()
        }
    }

    @Test
    @Order(1)
    fun `a sidebar is shown, updated and removed`() = log.step {
        val bot = scenario.connect("SideTour")
        val shown = bot.packetMark()
        val sidebarId = probe.createSidebar("SideTour", "TourTitle", "line-one")

        val objective = bot.awaitPacket<ClientboundSetObjectivePacket>("the sidebar", shown) {
            it.action == ObjectiveAction.ADD && it.displayName.plain() == "TourTitle"
        }
        bot.awaitPacket<ClientboundSetDisplayObjectivePacket>("the sidebar slot", shown) {
            it.position == ScoreboardPosition.SIDEBAR && it.name == objective.name
        }
        bot.awaitScoreLine(objective.name, "line-one", shown)
        bot.awaitScoreLine(objective.name, "tour-static", shown)

        val updated = bot.packetMark()
        probe.setSidebarLine(sidebarId, "line-two")

        bot.awaitScoreLine(objective.name, "line-two", updated)

        val closed = bot.packetMark()
        assertTrue(probe.closeSidebar(sidebarId))

        bot.awaitPacket<ClientboundSetObjectivePacket>("the sidebar's removal", closed) {
            it.action == ObjectiveAction.REMOVE && it.name == objective.name
        }
    }

    @Test
    @Order(2)
    fun `an entity and a block glow for the viewer only while they are made to`() = log.step {
        val bot = scenario.connect("GlowTour")
        val standId = probe.spawnStand("GlowTour")
        bot.awaitEntitySpawn(EntityType.ARMOR_STAND, "the armor stand") { it.entityId == standId }

        val glowing = bot.packetMark()
        probe.glowEntity("GlowTour", standId, "RED")

        bot.awaitPacket<ClientboundSetEntityDataPacket>("the glowing flag", glowing) {
            it.entityId == standId && it.hasGlowingFlag(true)
        }
        bot.awaitPacket<ClientboundSetPlayerTeamPacket>("the red team of the stand", glowing) {
            "${it.color}".contains("RED", ignoreCase = true)
        }

        val unglowing = bot.packetMark()
        probe.unglowEntity("GlowTour", standId)

        bot.awaitPacket<ClientboundSetEntityDataPacket>("the cleared glowing flag", unglowing) {
            it.entityId == standId && it.hasGlowingFlag(false)
        }

        val feet = probe.position("GlowTour")
        val block = BlockPosition(feet.x + BLOCK_DISTANCE, feet.y, feet.z)
        probe.glowBlock("GlowTour", block, "GREEN")

        val marker = bot.awaitEntitySpawn(EntityType.SHULKER, "the glow marker at $block") {
            it.blockPosition == block
        }

        probe.unglowBlock("GlowTour", block)
        bot.awaitEntityRemoved(marker.entityId)
    }

    @Test
    @Order(3)
    fun `block data is cleared when a player breaks the block`() = log.step {
        val bot = scenario.connect("BreakTour")
        probe.setGameMode("BreakTour", "CREATIVE")
        val block = probe.place("BreakTour", "STONE")
        probe.storeBlockData(world, block, "player-break")

        assertEquals("player-break", probe.blockData(world, block))

        bot.startBreaking(block)

        awaitUntil("the player to break the block") { probe.blockType(world, block) == "AIR" }
        assertNull(probe.blockData(world, block))
        assertEquals(emptyList<String>(), probe.chunkDataKeys(world, block))
    }

    @Test
    @Order(4)
    fun `block data moves with a block that a piston pushes and stays with no block it left`() =
        log.step {
            val bot = scenario.connect("PistonTour")
            val feet = probe.position("PistonTour")
            val piston = BlockPosition(
                feet.chunkX * CHUNK_SIZE + 4,
                feet.y,
                feet.chunkZ * CHUNK_SIZE + 4,
            )
            val origin = piston.copy(x = piston.x + 1)
            val destination = piston.copy(x = piston.x + 2)
            assertTrue(bot.isConnected)

            probe.pushWithPiston(world, piston, "pushed")

            awaitUntil("the piston to push the stone block") {
                probe.blockType(world, destination) == "STONE"
            }
            assertEquals("pushed", probe.blockData(world, destination))
            assertNull(probe.blockData(world, origin))
        }

    @Test
    @Order(5)
    fun `a visualizer shows its points in the overworld and in a second world`() = log.step {
        val bot = scenario.connect("VizTour")
        val worlds = probe.worlds()
        val otherWorld = worlds.firstOrNull { it != world && it.endsWith("nether") }
            ?: worlds.first { it != world }

        val feet = probe.position("VizTour")
        val overworldPoint = chunkCentre(feet.chunkX, feet.chunkZ, feet.y)
        probe.visualize("VizTour", listOf(overworldPoint))
        bot.awaitBlockDisplayAt(overworldPoint)

        probe.setGameMode("VizTour", "CREATIVE")
        assertEquals(otherWorld, probe.teleportToWorld("VizTour", otherWorld, OTHER_WORLD_ARRIVAL))

        val otherPoint = chunkCentre(OTHER_WORLD_ARRIVAL.chunkX, OTHER_WORLD_ARRIVAL.chunkZ, 100)
        probe.visualize("VizTour", listOf(otherPoint))
        bot.awaitBlockDisplayAt(otherPoint)
    }

    @Test
    @Order(6)
    fun `a packet listener sees packets, cancels the ones it is asked to and stops when removed`() =
        log.step {
            val bot = scenario.connect("PacketTour")
            probe.packetListener("register")

            bot.selectHotbarSlot(4)
            probe.awaitInventory("PacketTour", "hotbar slot 4 selected") { it.heldSlot == 4 }

            bot.selectHotbarSlot(BLOCKED_SLOT)
            awaitUntil("the listener to see the selection of the blocked slot") {
                probe.packetListener("counts").startsWith("selections=2 ")
            }
            assertEquals(4, probe.inventory("PacketTour").heldSlot)

            val messages = bot.packetMark()
            probe.sendText("PacketTour", "tour-visible")
            probe.sendText("PacketTour", "tour-blocked")
            probe.sendText("PacketTour", "tour-after")

            bot.awaitPacket<ClientboundSystemChatPacket>("the last message", messages) {
                it.content.plain() == "tour-after"
            }
            val received = bot.packets<ClientboundSystemChatPacket>(messages)
                .map { packet -> packet.content.plain() }

            assertTrue("tour-visible" in received, "received $received")
            assertFalse("tour-blocked" in received, "received $received")
            val seen = probe.packetListener("counts").substringAfter("messages=").toInt()
            assertTrue(seen >= 3, "The listener saw $seen messages.")

            probe.packetListener("unregister")
            bot.selectHotbarSlot(BLOCKED_SLOT)
            probe.awaitInventory("PacketTour", "hotbar slot 7 selected") {
                it.heldSlot == BLOCKED_SLOT
            }
        }

    @Test
    @Order(7)
    fun `every dialog builder produces a dialog the client is shown`() = log.step {
        val bot = scenario.connect("DialogTour")

        for (kind in DIALOG_KINDS) {
            val shown = bot.packetMark()
            probe.showDialog("DialogTour", kind)

            bot.awaitPacket<ClientboundShowDialogGamePacket>("the $kind dialog", shown) {
                val dialog = it.dialog

                dialog.isCustom &&
                    "tour-dialog-$kind" in "${dialog.custom()}" &&
                    kind.replace('-', '_') in "${dialog.custom()}"
            }
        }
    }

    @Test
    @Order(8)
    fun `each dispatcher runs on a thread that owns what it promises, also after a move`() =
        log.step {
            scenario.connect("DispatchTour")

            val results = probe.checkDispatchers("DispatchTour")

            for (key in listOf("global", "region", "entity", "async")) {
                assertEquals("true", results[key], "$key in $results")
            }

            assertEquals("ok", results["guardEntity"], "$results")
            assertTrue(
                results["guardAsync"] != "none",
                "The guard accepted an async thread: $results",
            )
            assertEquals("true", results["moved"], "$results")
            assertEquals("true", results["entityAfterTeleport"], "$results")
            assertEquals("true", results["regionAfterTeleport"], "$results")
        }

    @Test
    @Order(9)
    fun `an item built with the item DSL holds its name, lore and meta and shows its lore`() =
        log.step {
            val bot = scenario.connect("ItemTour")

            val reply = probe.giveDslItem("ItemTour", slot = 2)

            assertEquals(
                "DIAMOND_SWORD:1 name=TourBlade lore=tour-lore-one|tour-lore-two unbreakable=true",
                reply,
            )
            assertEquals(
                listOf("tour-lore-one", "tour-lore-two"),
                bot.awaitInventoryLore(HOTBAR_START + 2),
            )
        }

    @Test
    @Order(10)
    fun `a temporary inventory replaces the inventory and gives it back`() = log.step {
        scenario.connect("TempTour")
        val temporary = TemporaryInventoryProbe(scenario.server, probe)
        probe.give("TempTour", slot = 0, material = "DIRT", amount = 5)

        val begun = temporary.begin("TempTour", "tour:edit", "0:DIAMOND:1")

        assertTrue(begun.startsWith("started"), begun)
        assertEquals(mapOf(0 to "DIAMOND:1"), probe.inventory("TempTour").slots)
        assertTrue(temporary.session("TempTour").startsWith("tour:edit"))
        assertTrue(temporary.end("TempTour", async = true))
        assertEquals(mapOf(0 to "DIRT:5"), probe.inventory("TempTour").slots)
    }

    @Test
    @Disabled("Red until FX-009 (GitHub issue #511) fixes skipTimeSmoothly for a skip of 50 ticks")
    @Order(11)
    fun `a smooth time skip of 50 ticks advances the world's time`() = log.step {
        val bot = scenario.connect("Skip50Tour")
        val clock = bot.packetMark()

        val reply = probe.skipTime(world, SMALL_SKIP)

        assertSkipped(reply, SMALL_SKIP)
        bot.awaitClockAtLeast(reply.timeBefore() + SMALL_SKIP, clock)
    }

    @Test
    @Order(12)
    fun `a smooth time skip of 200 ticks advances the world's time`() = log.step {
        val bot = scenario.connect("Skip200Tour")
        val clock = bot.packetMark()

        val reply = probe.skipTime(world, LARGE_SKIP)

        assertSkipped(reply, LARGE_SKIP)
        bot.awaitClockAtLeast(reply.timeBefore() + LARGE_SKIP, clock)
    }

    @Test
    @Order(99)
    fun `the console logged no finding outside the steps, the shutdown included`() {
        scenario.stop()
        Thread.sleep(SHUTDOWN_SETTLE_MILLIS)

        failOnFindings("The console logged findings that no step ran in:", log.unclaimedFindings())

        for (note in log.notes()) {
            println("NOTE (known server noise, not a finding): $note")
        }
    }

    private fun Bot.awaitScoreLine(objective: String, text: String, from: Int) {
        awaitPacket<ClientboundSetScorePacket>("the sidebar line '$text'", from) {
            it.objective == objective && it.display.plain() == text
        }
    }

    private fun Bot.awaitBlockDisplayAt(position: BlockPosition) {
        awaitEntitySpawn(EntityType.BLOCK_DISPLAY, "a block display at $position") { spawn ->
            spawn.blockPosition == position
        }
    }

    private fun Bot.awaitClockAtLeast(totalTicks: Long, from: Int) {
        awaitPacket<ClientboundSetTimePacket>("a world clock of at least $totalTicks ticks", from) {
            it.clockUpdates.values.any { clock -> clock.totalTicks >= totalTicks }
        }
    }

    private fun ClientboundSetEntityDataPacket.hasGlowingFlag(isGlowing: Boolean): Boolean {
        val flags = metadata.filterIsInstance<ByteEntityMetadata>()
            .firstOrNull { it.id == ENTITY_FLAGS_INDEX }
            ?: return false

        return (flags.value.toInt() and GLOWING_FLAG != 0) == isGlowing
    }

    private fun assertSkipped(reply: String, ticks: Int) {
        assertTrue(reply.startsWith("result=SUCCESS "), reply)
        assertTrue(reply.timeAfter() - reply.timeBefore() >= ticks, reply)
    }

    private fun String.timeBefore(): Long = substringAfter("before=").substringBefore(' ').toLong()

    private fun String.timeAfter(): Long = substringAfter("after=").toLong()

    private fun awaitUntil(description: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + AWAIT_NANOS

        while (!condition()) {
            if (System.nanoTime() > deadline) {
                scenario.server.fail("Waited for $description.")
            }

            Thread.sleep(POLL_MILLIS)
        }
    }

    private fun chunkCentre(chunkX: Int, chunkZ: Int, y: Int): BlockPosition {
        return BlockPosition(
            chunkX * CHUNK_SIZE + CHUNK_SIZE / 2,
            y,
            chunkZ * CHUNK_SIZE + CHUNK_SIZE / 2,
        )
    }

    private companion object {

        const val CHUNK_SIZE = 16

        const val BLOCK_DISTANCE = 3

        const val HOTBAR_START = 36

        const val BLOCKED_SLOT = 7

        const val SMALL_SKIP = 50

        const val LARGE_SKIP = 200

        /**
         * The index of the shared flags in an entity's metadata, whose bit 6 is glowing.
         */
        const val ENTITY_FLAGS_INDEX = 0

        const val GLOWING_FLAG = 0x40

        /**
         * Where a player arrives in a second world: its chunk is the one at the world's origin.
         */
        val OTHER_WORLD_ARRIVAL = BlockPosition(8, 80, 8)

        val DIALOG_KINDS = listOf("notice", "confirmation", "multi-action", "server-links")

        const val AWAIT_NANOS = 10_000_000_000L

        const val POLL_MILLIS = 100L

        const val SHUTDOWN_SETTLE_MILLIS = 500L
    }
}
