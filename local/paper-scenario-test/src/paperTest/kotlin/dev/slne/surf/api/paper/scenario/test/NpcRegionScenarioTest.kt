package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * NPCs and viewers far apart, which on SurfCanvas are in regions of their own: a viewer is added
 * from another region, moves between the regions and clicks, and no thread check fails.
 *
 * On Paper there is one region, so only the behaviour is checked there.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NpcRegionScenarioTest {

    private lateinit var scenario: ScenarioServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `npcs and viewers in two regions work without a thread error`() {
        probe.request("npc-world", "ticket", "world", FAR_CHUNK, FAR_CHUNK, "add")
        val here = scenario.connect("Here")
        val there = scenario.connect("There")
        probe.teleport("Here", BlockPosition(8, -60, 11))
        probe.teleport("There", BlockPosition(FAR, -60, FAR + 3))

        createTurner("near", NPC)
        createTurner("far", FAR_NPC)
        here.awaitAngle(NPC, NPC, yaw = 0f)
        there.awaitAngle(FAR_NPC, FAR_NPC, yaw = 0f)

        probe.request("npc", "viewer", "guide", FAR_NPC + 4, -60, FAR_NPC)
        assertEquals("true", probe.request("npc", "add", "guide", "Here"))
        Thread.sleep(SETTLE_MILLIS)
        assertEquals(emptyList<SeenMannequin>(), here.mannequinsAt(FAR_NPC + 4, FAR_NPC))

        probe.teleport("Here", BlockPosition(FAR + 3, -60, FAR))
        here.awaitMannequin(FAR_NPC + 4, FAR_NPC, "the viewer NPC")
        here.awaitAngle(FAR_NPC, FAR_NPC, yaw = -90f)
        there.awaitAngle(FAR_NPC, FAR_NPC, yaw = 0f)

        probe.request("npc", "clicks")
        here.attack(here.awaitMannequin(FAR_NPC, FAR_NPC).entityId)
        assertEquals("far LEFT_CLICK Here owned=true", probe.awaitClicks())

        probe.teleport("Here", BlockPosition(8, -60, 11))
        here.awaitAngle(NPC, NPC, yaw = 0f)
        assertEquals("true", probe.request("npc", "remove", "guide", "Here"))
        probe.teleport("Here", BlockPosition(FAR + 3, -60, FAR))
        here.awaitAngle(FAR_NPC, FAR_NPC, yaw = -90f)
        Thread.sleep(SETTLE_MILLIS)
        assertEquals(emptyList<SeenMannequin>(), here.mannequinsAt(FAR_NPC + 4, FAR_NPC))

        for (name in listOf("near", "far", "guide")) {
            assertEquals("true", probe.request("npc", "delete", name))
        }
        Thread.sleep(SETTLE_MILLIS)
        assertEquals("none", probe.request("npc-world", "kept-rotations"))
        assertEquals(emptyList<String>(), scenario.server.errorLines())
    }

    private fun createTurner(name: String, position: Double) {
        probe.request("npc", "global", name, position, -60, position, 0, 0, "PER_PLAYER", name)
    }

    private companion object {
        const val NPC = 8.5
        const val FAR = 5008
        const val FAR_NPC = 5008.5
        const val FAR_CHUNK = FAR shr 4
        const val SETTLE_MILLIS = 2_000L
    }
}
