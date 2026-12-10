package dev.slne.surf.api.paper.scenario.test

import net.kyori.adventure.key.Key
import org.cloudburstmc.nbt.NbtMap
import org.geysermc.mcprotocollib.protocol.packet.common.serverbound.ServerboundCustomClickActionPacket
import org.geysermc.mcprotocollib.protocol.packet.ingame.clientbound.ClientboundShowDialogGamePacket
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0034: the search action of `searchDialog` sits on the confirmation's no button, which the
 * client runs when the dialog is dismissed with Escape, so Escape searches instead of closing. The
 * callbacks are single-use by default, so a search dialog that is shown again stops answering.
 *
 * The bot reads the shown dialog's buttons and sends the action a button carries back, as the
 * client does when the player presses it. Escape is the action of the no button; that mapping is
 * the client's and is cited here, not exercised.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0034ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0034")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `dismissing the dialog with Escape runs onClose and not onSearch`() {
        val bot = scenario.connect("EscapeBot")
        val dialog = show(bot, FRESH)

        bot.send(press(dialog.getCompound("no"), "escape-query"))

        val events = awaitEvent("escape-query")

        assertFalse("search:escape-query" in events, "Escape ran onSearch: $events")
        assertTrue("close:escape-query" in events, "Escape did not run onClose: $events")
    }

    @Test
    fun `a dialog that is shown again still runs the search`() {
        val bot = scenario.connect("AgainBot")

        val first = show(bot, FRESH)
        bot.send(press(searchButton(first), "first-query"))
        awaitEvent("first-query")

        val second = show(bot, AGAIN)
        bot.send(press(searchButton(second), "second-query"))
        val events = awaitEvent("second-query")

        assertTrue("search:first-query" in events, "The first search did not run: $events")
        assertTrue(
            "search:second-query" in events,
            "The search of the shown-again dialog did not run: $events",
        )
    }

    private fun show(bot: Bot, mode: String): NbtMap {
        val from = bot.packetMark()

        probe.request("fr0034-show", bot.name, mode)

        val packet = bot.awaitPacket(
            ClientboundShowDialogGamePacket::class.java,
            "the search dialog",
            from,
        )

        return packet.dialog.custom()
    }

    private fun searchButton(dialog: NbtMap): NbtMap {
        return listOf("yes", "no")
            .map(dialog::getCompound)
            .single { button -> "Suchen" in "${button["label"]}" }
    }

    private fun press(button: NbtMap, query: String): ServerboundCustomClickActionPacket {
        val action = button.getCompound("action")
        val builder = NbtMap.builder()
        builder.putAll(action.getCompound("additions"))
        builder.putString("search", query)
        val payload = builder.build()

        return ServerboundCustomClickActionPacket(Key.key(action.getString("id")), payload)
    }

    private fun awaitEvent(query: String): String {
        return probe.awaitReply("fr0034-state") { events -> query in events }
    }

    private companion object {
        const val FRESH = "fresh"
        const val AGAIN = "again"
    }
}
