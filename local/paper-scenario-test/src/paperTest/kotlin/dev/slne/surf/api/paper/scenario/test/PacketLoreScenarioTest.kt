package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * Checks surf-api's packet lore: a keyed lore handler changes the lore a client is shown only for
 * items whose persistent data container holds its key.
 *
 * A server of its own, because a registered lore handler also rewrites the state ids of container
 * clicks, which other scenarios rely on.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PacketLoreScenarioTest {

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
    fun `a keyed lore handler shows its line only on items that hold its key`() {
        val bot = scenario.connect("LoreViewer")
        probe.registerLoreHandler(MARKED_KEY, LORE_LINE)

        probe.giveMarked("LoreViewer", slot = 0, material = "DIRT", pdcKey = MARKED_KEY)
        probe.give("LoreViewer", slot = 1, material = "DIRT", amount = 1)
        probe.giveMarked("LoreViewer", slot = 2, material = "STONE", pdcKey = OTHER_KEY)

        assertEquals(listOf(LORE_LINE), bot.awaitInventoryLore(HOTBAR_START))
        assertEquals(emptyList<String>(), bot.awaitInventoryLore(HOTBAR_START + 1))
        assertEquals(emptyList<String>(), bot.awaitInventoryLore(HOTBAR_START + 2))
    }

    private companion object {

        const val MARKED_KEY = "surfscenarioprobe:lore_marked"

        /**
         * A key no lore handler is registered for, so the item has a persistent data container
         * that matches nothing.
         */
        const val OTHER_KEY = "surfscenarioprobe:lore_other"

        const val LORE_LINE = "ScenarioLore"

        /**
         * The inventory menu's slot that shows the first hotbar slot.
         */
        const val HOTBAR_START = 36
    }
}
