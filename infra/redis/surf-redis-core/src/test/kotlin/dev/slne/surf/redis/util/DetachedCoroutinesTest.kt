package dev.slne.surf.redis.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Verifies the bridge to the parts that still use Reactor: when its block starts and what ends it.
 */
class DetachedCoroutinesTest {

    @Test
    fun `monoOf starts its block before subscribe returns inside an unconfined coroutine`() {
        runBlocking {
            launch(Dispatchers.Unconfined) {
                var isStarted = false

                monoOf { isStarted = true }.subscribe()

                assertTrue(isStarted)
            }
        }
    }

    @Test
    fun `disposing the subscription of monoOf cancels its block`() {
        var isRunning = false
        val subscription = monoOf<Unit> {
            isRunning = true
            try {
                awaitCancellation()
            } finally {
                isRunning = false
            }
        }.subscribe()
        assertTrue(isRunning, "control: the block waits")

        subscription.dispose()

        assertFalse(isRunning, "the block runs on after the disposal")
    }
}
