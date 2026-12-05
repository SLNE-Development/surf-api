package dev.slne.surf.api.paper.scenario.test

import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * FR-0003: checks that `createChatSessionSnapshot` waits for the player's `MessageSignatureCache`
 * without holding its `LastSeenMessagesValidator`, the lock order the server's
 * `sendPlayerChatMessage` uses.
 *
 * The probe holds the cache on a helper thread, calls `createChatSessionSnapshot` on the player's
 * tick thread, and reads the tick thread's monitors while it waits for the cache. The wait is
 * released after the observation, so the server never deadlocks. A snapshot that takes the cache
 * first holds no other chat monitor while it waits.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FR0003ReproScenarioTest {

    private lateinit var scenario: ReproServer

    private val probe get() = scenario.probe

    @BeforeAll
    fun startServer() {
        scenario = ReproServer.start("repro-fr0003")
    }

    @AfterAll
    fun stopServer() {
        if (::scenario.isInitialized) {
            scenario.close()
        }
    }

    @Test
    fun `a chat session snapshot waiting for the signature cache holds no other chat lock`() {
        scenario.connect("ChatSnapshot")

        val observed = probe.request("chat-lock-order", "ChatSnapshot")
        val words = observed.split(' ').associate { word ->
            word.substringBefore('=') to word.substringAfter('=', "")
        }

        assertEquals("BLOCKED", words["state"], "The snapshot must wait for the cache: $observed")
        assertEquals(
            "MessageSignatureCache",
            words["waitingOn"],
            "The snapshot must wait for the cache: $observed",
        )
        assertFalse(
            "LastSeenMessagesValidator" in words["holds"].orEmpty(),
            "A snapshot that waits for the cache while it holds the last-seen validator can " +
                "deadlock with the chat thread, which takes them in the opposite order: $observed",
        )
    }
}
