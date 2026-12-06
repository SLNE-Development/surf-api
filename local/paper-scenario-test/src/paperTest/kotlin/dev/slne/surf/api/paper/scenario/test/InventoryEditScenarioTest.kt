package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.InventoryEditProbe
import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * `editInventory` of an online player and of a player who is logging in.
 *
 * An online player's edit runs against the live inventory, which the client is shown. An edit
 * issued while a login waits in its configuration phase waits for the outcome of the login: it
 * runs against the live inventory once the player joined, or against the player's file once the
 * login was aborted. Each edit puts an item with the lore line [InventoryEditProbe.EDITED_LORE]
 * into the first hotbar slot.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class InventoryEditScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("inventory-edit")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `an edit of an online player changes the inventory the player sees`() {
        val bot = scenario.connect(ONLINE_PLAYER)

        probe.request("inventory-edit", "wait", ONLINE_PLAYER, FIRST_SLOT, "DIAMOND")

        assertEquals(
            mapOf(FIRST_SLOT to "DIAMOND:1"),
            probe.inventory(ONLINE_PLAYER).slots,
            "The live inventory after the edit",
        )
        assertEquals(
            listOf(InventoryEditProbe.EDITED_LORE),
            bot.awaitInventoryLore(FIRST_HOTBAR_MENU_SLOT),
            "The lore the client is shown in the first hotbar slot",
        )
    }

    @Test
    fun `an edit issued during a login applies once the player joined`() {
        val joining = startHeldLogin(JOINING_PLAYER)

        startEditDuringLogin(JOINING_PLAYER, "EMERALD")
        probe.request("login-hold", "release", JOINING_PLAYER)

        val bot = joining.get(JOIN_TIMEOUT.toSeconds(), TimeUnit.SECONDS)

        assertEquals("done", awaitSettledEdit(JOINING_PLAYER), "The edit after the join")
        assertEquals(
            mapOf(FIRST_SLOT to "EMERALD:1"),
            probe.inventory(JOINING_PLAYER).slots,
            "The live inventory after the join",
        )
        assertEquals(
            listOf(InventoryEditProbe.EDITED_LORE),
            bot.awaitInventoryLore(FIRST_HOTBAR_MENU_SLOT),
            "The lore the client is shown in the first hotbar slot",
        )
    }

    @Test
    fun `an edit issued during an aborted login reaches the player's file`() {
        val aborted = startHeldLogin(ABORTED_PLAYER)

        startEditDuringLogin(ABORTED_PLAYER, "GOLD_INGOT")
        probe.request("login-hold", "abort", ABORTED_PLAYER)

        assertEquals("done", awaitSettledEdit(ABORTED_PLAYER), "The edit after the abort")
        assertTrue(
            aborted.handle { _, failure -> failure != null }
                .get(JOIN_TIMEOUT.toSeconds(), TimeUnit.SECONDS),
            "The aborted login joined",
        )

        val bot = scenario.connect(ABORTED_PLAYER)

        assertEquals(
            mapOf(FIRST_SLOT to "GOLD_INGOT:1"),
            probe.inventory(ABORTED_PLAYER).slots,
            "The inventory loaded from the file at the next join",
        )
        assertEquals(
            listOf(InventoryEditProbe.EDITED_LORE),
            bot.awaitInventoryLore(FIRST_HOTBAR_MENU_SLOT),
            "The lore the client is shown in the first hotbar slot",
        )
    }

    /**
     * Arms a hold for [player], joins a bot as [player] in the background and waits until its
     * login waits in the hold.
     *
     * @return the join, which completes with the bot once the player spawned
     */
    private fun startHeldLogin(player: String): CompletableFuture<Bot> {
        probe.request("login-hold", "hold", player)

        val from = scenario.server.mark()
        val joining = CompletableFuture.supplyAsync { scenario.connect(player) }

        probe.awaitEvent(ProbeProtocol.LOGIN_HELD, player, from)

        return joining
    }

    /**
     * Starts an edit that puts [material] into the first slot of [player], whose login waits in
     * a hold, and asserts that it stays pending while the login waits.
     */
    private fun startEditDuringLogin(player: String, material: String) {
        probe.request("inventory-edit", "start", player, FIRST_SLOT, material)

        val settledDuringLogin = pollUntil(WHILE_HELD) { editStatus(player) != PENDING }

        assertFalse(
            settledDuringLogin,
            "The edit settled while the login waited: ${editStatus(player)}",
        )
    }

    private fun awaitSettledEdit(player: String): String {
        return probe.awaitReply("inventory-edit", "status", player) { status ->
            status != PENDING
        }
    }

    private fun editStatus(player: String): String {
        return probe.request("inventory-edit", "status", player)
    }

    private companion object {

        const val ONLINE_PLAYER = "LiveEditTarget"
        const val JOINING_PLAYER = "JoinEditTarget"
        const val ABORTED_PLAYER = "AbortEditTarget"

        const val FIRST_SLOT = 0

        /**
         * The first hotbar slot in the client's inventory menu, where storage slot 0 is shown.
         */
        const val FIRST_HOTBAR_MENU_SLOT = 36

        const val PENDING = "pending"

        /**
         * How long an edit must stay pending while a login waits in the hold.
         */
        val WHILE_HELD: Duration = Duration.ofSeconds(1)

        val JOIN_TIMEOUT: Duration = Duration.ofSeconds(30)
    }
}
