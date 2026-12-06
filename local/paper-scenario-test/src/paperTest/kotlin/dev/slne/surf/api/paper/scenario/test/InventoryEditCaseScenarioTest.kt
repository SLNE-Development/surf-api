package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.InventoryEditCaseProbe
import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * The same `editInventory` edits give the same storage slots whether the player is online or
 * offline.
 *
 * Each case runs the probe's `inventory-edit-case` against a player who holds
 * [InventoryEditCaseProbe.HELD_SLOT]: online against the live inventory, offline against the file
 * of a player who quit, whose inventory is read after the next join.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryEditCaseScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("inventory-edit-case")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a main hand set through the equipment lands in the held slot online`() {
        assertOnlineCase("OnMainHand", "main-hand", PREPARED + (HELD to "DIAMOND:1"))
    }

    @Test
    fun `a main hand set through the equipment lands in the held slot offline`() {
        assertOfflineCase("OffMainHand", "main-hand", PREPARED + (HELD to "DIAMOND:1"))
    }

    @Test
    fun `a replaced entry of the held slot wins over the main hand online`() {
        assertOnlineCase("OnHandSlot", "main-hand-replaced-slot", PREPARED + (HELD to "EMERALD:1"))
    }

    @Test
    fun `a replaced entry of the held slot wins over the main hand offline`() {
        assertOfflineCase(
            "OffHandSlot",
            "main-hand-replaced-slot",
            PREPARED + (HELD to "EMERALD:1"),
        )
    }

    @Test
    fun `an in-place change of the held entry wins over the main hand online`() {
        assertOnlineCase(
            "OnHandInPlace",
            "main-hand-then-in-place",
            PREPARED + (HELD to "COBBLESTONE:5"),
        )
    }

    @Test
    fun `an in-place change of the held entry wins over the main hand offline`() {
        assertOfflineCase(
            "OffHandInPlace",
            "main-hand-then-in-place",
            PREPARED + (HELD to "COBBLESTONE:5"),
        )
    }

    @Test
    fun `a shortened list empties the trailing slots online`() {
        assertOnlineCase("OnShorten", "shorten", mapOf(0 to "STONE:1", 1 to "DIRT:1"))
    }

    @Test
    fun `a shortened list empties the trailing slots offline`() {
        assertOfflineCase("OffShorten", "shorten", mapOf(0 to "STONE:1", 1 to "DIRT:1"))
    }

    @Test
    fun `entries beyond the storage slots are ignored online`() {
        assertOnlineCase("OnExtend", "extend", PREPARED)
    }

    @Test
    fun `entries beyond the storage slots are ignored offline`() {
        assertOfflineCase("OffExtend", "extend", PREPARED)
    }

    @Test
    fun `an edit that throws changes no storage slot online`() {
        assertOnlineCase("OnThrow", "throw", PREPARED, expectedReply = FAILED_ON_PURPOSE)
    }

    @Test
    fun `an edit that throws changes no storage slot offline`() {
        assertOfflineCase("OffThrow", "throw", PREPARED, expectedReply = FAILED_ON_PURPOSE)
    }

    private fun assertOnlineCase(
        player: String,
        case: String,
        expectedSlots: Map<Int, String>,
        expectedReply: String = "ok",
    ) {
        holdSlot(scenario.connect(player), player)

        val reply = probe.request("inventory-edit-case", player, case)

        assertEquals(expectedReply, reply, "The reply of the edit")
        assertEquals(expectedSlots, probe.inventory(player).slots, "The live inventory")
    }

    private fun assertOfflineCase(
        player: String,
        case: String,
        expectedSlots: Map<Int, String>,
        expectedReply: String = "ok",
    ) {
        val bot = scenario.connect(player)

        holdSlot(bot, player)
        quitAndAwaitSave(bot, player)

        val reply = probe.request("inventory-edit-case", player, case)

        scenario.connect(player)

        val inventory = probe.inventory(player)

        assertEquals(expectedReply, reply, "The reply of the edit")
        assertEquals(HELD, inventory.heldSlot, "The held slot after the next join")
        assertEquals(expectedSlots, inventory.slots, "The inventory loaded at the next join")
    }

    private fun holdSlot(bot: Bot, player: String) {
        bot.selectHotbarSlot(HELD)

        assertTrue(
            pollUntil { probe.inventory(player).heldSlot == HELD },
            "The player never held slot $HELD",
        )
    }

    private fun quitAndAwaitSave(bot: Bot, player: String) {
        val quit = scenario.server.mark()

        bot.disconnect()
        probe.awaitEvent(ProbeProtocol.QUIT, player, quit)

        val profile = probe.awaitReply("offline-profile", player) { reply ->
            SAVED_AND_OFFLINE in reply
        }

        assertTrue(SAVED_AND_OFFLINE in profile, "The quit never saved the player's file: $profile")
    }

    private companion object {

        const val HELD = InventoryEditCaseProbe.HELD_SLOT

        /**
         * The storage slots after the probe's preparing edit.
         */
        val PREPARED = mapOf(
            0 to "STONE:1",
            1 to "DIRT:1",
            HELD to "COBBLESTONE:1",
            35 to "OAK_LOG:1",
        )

        const val FAILED_ON_PURPOSE = "failed IllegalStateException"

        /**
         * The `offline-profile` reply once the quit has saved the player's file.
         */
        const val SAVED_AND_OFFLINE = "exists=true online=false"
    }
}
