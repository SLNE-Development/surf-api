package dev.slne.surf.api.paper.scenario.test

import dev.slne.surf.api.paper.scenario.probe.DisableOwnershipLog
import dev.slne.surf.api.paper.scenario.probe.TemporaryInventoryDisableHook
import dev.slne.surf.api.paper.scenario.probe.TemporaryInventoryEndContextLog
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * Stops the server while the probe owns a temporary inventory session and checks that the session
 * ends and the player gets the original inventory back.
 *
 * The probe observes its own end event and calls `endAsync()` in its disable phase. That phase must
 * own the player while the server stops, also on SurfCanvas, which disables a plugin on a thread of
 * its own.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TemporaryInventoryOwnerDisableScenarioTest {

    private lateinit var scenario: ScenarioServer
    private lateinit var sessions: TemporaryInventoryProbe

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ScenarioServer.start()
        sessions = TemporaryInventoryProbe(scenario.server, scenario.probe)
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `stopping the server ends the session while its owner is still enabled`() {
        val bot = scenario.connect("Stopper")
        probe.give("Stopper", slot = 3, material = "DIRT", amount = 5)
        val sessionId = beginSession("Stopper")
        val position = probe.position("Stopper")

        scenario.stop()

        try {
            bot.awaitDisconnected()

            assertEquals(
                TemporaryInventoryProbe.EndEvent(
                    cause = "SHUTDOWN",
                    sessionId = sessionId,
                    state = SESSION_KEY,
                    discarded = TEMPORARY_ITEM,
                ),
                sessions.awaitEnd("Stopper", from = 0),
            )
            assertEquals(
                EndContext(
                    cause = "SHUTDOWN",
                    sessionId = sessionId,
                    ownsPlayer = true,
                    isProbeEnabled = true,
                ),
                awaitEndContext("Stopper", from = 0),
            )
            assertEquals(
                "false",
                probe.awaitEvent(TemporaryInventoryDisableHook.DISABLE_END_EVENT, "Stopper"),
            )
            assertEquals(
                "true",
                probe.awaitEvent(DisableOwnershipLog.DISABLE_OWNS_EVENT, "Stopper"),
            )
        } finally {
            scenario.start()
        }

        scenario.connect("Stopper")

        assertEquals(ORIGINAL_SLOTS, probe.inventory("Stopper").slots)
        assertEquals(NO_SESSION, sessions.session("Stopper"))
        assertEquals(0, sessions.endEventCount(sessionId))
        assertEquals(
            emptyList<String>(),
            probe.items(scenario.worldName, position, radius = DROP_RADIUS),
        )
    }

    /**
     * Begins a session that puts the temporary item into the first slot and returns its id.
     */
    private fun beginSession(player: String): String {
        val reply = sessions.begin(player, SESSION_KEY, "0:$TEMPORARY_ITEM")

        assertTrue(reply.startsWith("started "), reply)

        return reply.substringAfter("started ")
    }

    private fun awaitEndContext(player: String, from: Int): EndContext {
        val (cause, sessionId, ownsPlayer, isProbeEnabled) = probe
            .awaitEvent(TemporaryInventoryEndContextLog.END_CONTEXT_EVENT, player, from)
            .split(' ')

        return EndContext(
            cause = cause,
            sessionId = sessionId,
            ownsPlayer = ownsPlayer.toBooleanStrict(),
            isProbeEnabled = isProbeEnabled.toBooleanStrict(),
        )
    }

    /**
     * Where an end event fired.
     *
     * @property ownsPlayer whether the firing thread owned the player
     * @property isProbeEnabled whether the probe was still enabled
     */
    private data class EndContext(
        val cause: String,
        val sessionId: String,
        val ownsPlayer: Boolean,
        val isProbeEnabled: Boolean,
    )

    private companion object {

        const val SESSION_KEY = "probe:owner"

        const val TEMPORARY_ITEM = "DIAMOND_PICKAXE:1"

        const val NO_SESSION = "none"

        const val DROP_RADIUS = 8

        val ORIGINAL_SLOTS = mapOf(3 to "DIRT:5")
    }
}
