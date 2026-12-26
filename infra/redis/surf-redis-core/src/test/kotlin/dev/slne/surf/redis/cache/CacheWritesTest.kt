package dev.slne.surf.redis.cache

import kotlinx.coroutines.*
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

/**
 * Verifies that a cache write whose caller is cancelled discards the near entry, even when the
 * answer arrives before the caller has resumed.
 */
class CacheWritesTest {

    private val events = ArrayList<String>()

    @Test
    fun `an answer that arrives before the cancelled caller resumes is not applied`() {
        val answer = CompletableDeferred<Unit>()

        runBlocking {
            val caller = launch(start = CoroutineStart.UNDISPATCHED) {
                write { answer.await() }
            }
            caller.cancel()

            answer.complete(Unit)

            assertEquals(expected = listOf("discard"), actual = events)
        }
    }

    @Test
    fun `a caller cancelled while its write is sent gets no answer`() {
        runCaller { caller ->
            write { caller.cancel() }
        }

        assertEquals(expected = listOf("discard", "discard"), actual = events)
    }

    @Test
    fun `a caller cancelled while the answer is applied discards it afterwards`() {
        runCaller { caller ->
            write(onApply = { caller.cancel() }, send = {})
        }

        assertEquals(expected = listOf("apply", "discard", "discard"), actual = events)
    }

    private suspend fun write(onApply: () -> Unit = {}, send: suspend () -> Unit) {
        writeAndApply(
            write = send,
            apply = {
                events += "apply"
                onApply()
            },
            discard = { events += "discard" },
        )
        events += "returned"
    }

    private fun runCaller(call: suspend (caller: Job) -> Unit) {
        runBlocking {
            lateinit var caller: Job
            caller = launch(start = CoroutineStart.LAZY) { call(caller) }
            caller.join()
        }
    }
}
