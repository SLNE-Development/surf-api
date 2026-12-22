package dev.slne.surf.redis.util

import org.junit.jupiter.api.Test
import reactor.core.Disposable
import reactor.core.Disposables
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DisposableAwareTest {

    @Test
    fun `a failing dispose0 still disposes the poll subscription and rethrows`() {
        val poll = Disposables.single()
        val component = FailingComponent(poll)

        val failure = assertFailsWith<IllegalStateException> { component.dispose() }

        assertEquals(FAILURE_MESSAGE, failure.message)
        assertTrue(poll.isDisposed, "the poll subscription is still running")
    }

    private class FailingComponent(poll: Disposable) : DisposableAware() {
        init {
            trackDisposable(poll)
        }

        override fun dispose0() {
            error(FAILURE_MESSAGE)
        }
    }

    private companion object {
        const val FAILURE_MESSAGE = "Failed to unregister the listeners."
    }
}
