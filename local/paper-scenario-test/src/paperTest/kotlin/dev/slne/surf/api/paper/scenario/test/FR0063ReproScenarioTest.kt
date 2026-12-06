package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.ProbeProtocol
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0063: `editInventory` serializes nothing per player. Two concurrent edits of one
 * offline player both read the file, each applies its edit to its own copy, and the later write
 * discards the earlier edit although both calls returned normally.
 *
 * A bot joins and quits, so the player has a data file. The probe then makes two edits at once,
 * a diamond into slot 0 and an emerald into slot 1, and each edit callback waits for the other
 * callback, as two slow edits overlap. After a rejoin the player must have both items.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0063ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0063")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `two concurrent edits of an offline inventory both reach the file`() {
        val bot = scenario.connect(PLAYER)
        val quit = scenario.server.mark()

        bot.disconnect()
        probe.awaitEvent(ProbeProtocol.QUIT, PLAYER, quit)

        val profile = probe.awaitReply("offline-profile", PLAYER) { reply ->
            SAVED_AND_OFFLINE in reply
        }

        assertTrue(SAVED_AND_OFFLINE in profile, "The quit never saved the player's file: $profile")

        probe.request("offline-edit-race", PLAYER)
        scenario.connect(PLAYER)

        assertEquals(
            mapOf(0 to "DIAMOND:1", 1 to "EMERALD:1"),
            probe.inventory(PLAYER).slots,
            "The inventory after both edits",
        )
    }

    private companion object {

        const val PLAYER = "OfflineRacer"

        /**
         * The `offline-profile` reply once the quit has saved the player's file: the server
         * removes the player from the player list only after that save.
         */
        const val SAVED_AND_OFFLINE = "exists=true online=false"
    }
}
