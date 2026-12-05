package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0053: items in the player's own 2x2 crafting grid are missed by a temporary inventory
 * session while a plugin menu is open on top of the player's own inventory screen. They are not
 * stored with the original inventory, flow into the temporary inventory when the player closes
 * the screen, and are discarded as temporary items at the end of the session.
 *
 * Items in the grid survive a begin behind a plugin menu, and temporary items in the grid are
 * discarded at an end behind a plugin menu.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0053ReproScenarioTest {

    private lateinit var scenario: ReproServer
    private lateinit var sessions: TemporaryInventoryProbe

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0053")
        sessions = TemporaryInventoryProbe(scenario.server, scenario.probe)
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `items in the own crafting grid are returned to the original inventory at the end`() {
        val bot = scenario.connect(PLAYER)

        probe.give(PLAYER, slot = 0, material = "DIAMOND", amount = DIAMONDS)
        moveIntoCraftingGrid(PLAYER, bot)

        sessions.openMenu(PLAYER, KEY, TemporaryInventoryProbe.NONE)
        bot.awaitOpenContainer()

        val beforeBegin = scenario.server.mark()

        bot.click(BEGIN_BUTTON)

        val begin = sessions.awaitMenuBegin(PLAYER, beforeBegin)
        assertTrue(begin.startsWith("started "), begin)

        bot.closeOwnInventory()
        Thread.sleep(SETTLE_MILLIS)

        val beforeEnd = scenario.server.mark()

        assertTrue(sessions.end(PLAYER))

        val end = sessions.awaitEnd(PLAYER, beforeEnd)
        val restored = probe.inventory(PLAYER)

        assertEquals(
            "none",
            end.discarded,
            "The diamonds from the crafting grid must not be discarded as temporary items",
        )
        assertEquals(
            DIAMONDS,
            restored.slots.values.sumOf { item -> diamonds(item) },
            "The original inventory must hold the diamonds again: ${restored.slots}",
        )
    }

    @Test
    fun `temporary items in the own crafting grid are discarded at an end behind a menu`() {
        val bot = scenario.connect(LEAKER)

        probe.give(LEAKER, slot = ORIGINAL_SLOT, material = "EMERALD", amount = 1)
        val original = probe.inventory(LEAKER)

        val begin = sessions.begin(LEAKER, KEY, "0:STICK:$STICKS")
        assertTrue(begin.startsWith("started "), begin)

        moveIntoCraftingGrid(LEAKER, bot)
        sessions.openMenu(LEAKER, KEY, TemporaryInventoryProbe.NONE)
        bot.awaitOpenContainer()

        val beforeEnd = scenario.server.mark()

        assertTrue(sessions.end(LEAKER))

        val end = sessions.awaitEnd(LEAKER, beforeEnd)

        bot.closeContainer()
        probe.awaitInventory(LEAKER, "the menu closed") { it.view == "CRAFTING" }
        bot.closeOwnInventory()
        Thread.sleep(SETTLE_MILLIS)

        val restored = probe.inventory(LEAKER)

        assertEquals(
            "STICK:$STICKS",
            end.discarded,
            "The sticks in the crafting grid must be discarded as temporary items",
        )
        assertEquals(
            original.slots,
            restored.slots,
            "No temporary item may reach the original inventory",
        )
    }

    /**
     * Picks the stack up from the first hotbar slot of the player's own inventory screen and puts
     * it into the first slot of the crafting grid.
     */
    private fun moveIntoCraftingGrid(player: String, bot: Bot) {
        bot.click(HOTBAR_START)
        probe.awaitInventory(player, "the stack on the cursor") { it.cursor != "AIR" }

        bot.click(GRID_FIRST_INPUT)
        probe.awaitInventory(player, "the cursor empty") { it.cursor == "AIR" }
    }

    private fun diamonds(item: String): Int {
        return if (item.startsWith("DIAMOND:")) item.substringAfter(':').toInt() else 0
    }

    private companion object {

        const val PLAYER = "GridKeeper"

        const val KEY = "probe:fr0053"

        const val DIAMONDS = 2

        const val LEAKER = "GridLeaker"

        const val STICKS = 3

        const val ORIGINAL_SLOT = 20

        /**
         * The own inventory view: the result in slot 0, the inputs in 1 to 4, armor, the main
         * inventory, then the hotbar from slot 36.
         */
        const val GRID_FIRST_INPUT = 1

        const val HOTBAR_START = 36

        /**
         * The slot of the emerald that begins a session in the probe's menu.
         */
        const val BEGIN_BUTTON = 0

        /**
         * How long a close of the own inventory screen gets to reach the server; the probe
         * reports no change for it while the grid is empty.
         */
        const val SETTLE_MILLIS = 500L
    }
}
