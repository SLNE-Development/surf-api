package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0059: `setDefaultMaxStackSize` accepted 100, but the item stack codec stores a count of 1 to
 * 99, so a stack of 100 could not be saved and came back with a count of 1.
 *
 * The bridge must reject a maximum of 100. A stack of the largest accepted maximum, 99, must
 * survive a save: the bot quits, which saves its inventory, and rejoins.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0059ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0059")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a stack of 99 survives a save and a rejoin`() {
        val maximum = probe.request("set-max-stack-size", "STONE", 99)
        assertEquals("99", maximum)

        val bot = scenario.connect(PLAYER)

        probe.give(PLAYER, slot = 0, material = "STONE", amount = 99)
        assertEquals("STONE:99", probe.inventory(PLAYER).slots[0], "The stack before the save")

        val quit = scenario.server.mark()

        bot.disconnect()
        probe.awaitEvent(ProbeProtocol.QUIT, PLAYER, quit)
        scenario.connect(PLAYER)

        assertEquals(
            "STONE:99",
            probe.inventory(PLAYER).slots[0],
            "The stack after a save and a rejoin",
        )
    }

    @Test
    fun `a maximum stack size of 100 is rejected`() {
        val maximum = probe.request("set-max-stack-size", "STONE", 100)

        assertEquals("rejected", maximum)
    }

    private companion object {
        const val PLAYER = "StackNinetyNine"
    }
}
