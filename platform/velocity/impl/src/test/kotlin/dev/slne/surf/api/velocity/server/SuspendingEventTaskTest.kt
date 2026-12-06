package dev.slne.surf.api.velocity.server

import com.velocitypowered.api.event.Continuation
import dev.slne.surf.api.spring.context.surfCoroutineScope
import kotlinx.coroutines.*
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class SuspendingEventTaskTest {

    private val scope = surfCoroutineScope(
        "suspending-event-task-test",
        javaClass.classLoader,
        Dispatchers.Default,
    )

    @AfterEach
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun `a finished handler completes the event once`() {
        val continuation = RecordingContinuation()

        suspendingEventTask(scope) { withContext(Dispatchers.IO) {} }.execute(continuation)

        continuation.awaitCompletion()
        assertEquals(1, continuation.resumes.get())
        assertTrue(continuation.failures.isEmpty())
    }

    @Test
    fun `cancelling the scope cancels a suspended handler and completes the event once`() {
        val continuation = RecordingContinuation()
        val started = CompletableFuture<Unit>()
        val cancelled = CompletableFuture<Unit>()

        suspendingEventTask(scope) {
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }.execute(continuation)
        started.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)

        scope.cancel()

        continuation.awaitCompletion()
        cancelled.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        assertEquals(1, continuation.resumes.get())
        assertTrue(continuation.failures.isEmpty())
    }

    @Test
    fun `a handler of a cancelled scope does not run and completes the event once`() {
        val continuation = RecordingContinuation()
        val ran = AtomicInteger()
        scope.cancel()

        suspendingEventTask(scope) { ran.incrementAndGet() }.execute(continuation)

        continuation.awaitCompletion()
        assertEquals(0, ran.get())
        assertEquals(1, continuation.resumes.get())
        assertTrue(continuation.failures.isEmpty())
    }

    @Test
    fun `a failing handler completes the event with its exception and spares the scope`() {
        val failing = RecordingContinuation()
        val failure = IllegalStateException("handler failed")

        suspendingEventTask(scope) { throw failure }.execute(failing)

        failing.awaitCompletion()
        assertEquals(0, failing.resumes.get())
        assertSame(failure, failing.failures.single())
        assertTrue(scope.isActive)

        val next = RecordingContinuation()
        suspendingEventTask(scope) {}.execute(next)

        next.awaitCompletion()
        assertEquals(1, next.resumes.get())
    }

    @Test
    fun `a handler that cancels its own scope completes the event once without a failure`() {
        val continuation = RecordingContinuation()

        suspendingEventTask(scope) {
            scope.cancel()
            withContext(Dispatchers.IO) {}
        }.execute(continuation)

        continuation.awaitCompletion()
        assertEquals(1, continuation.resumes.get())
        assertTrue(continuation.failures.isEmpty())
    }

    @Test
    fun `a handler that cancels itself while its scope is active completes the event as failed`() {
        val continuation = RecordingContinuation()

        suspendingEventTask(scope) {
            withTimeout(1) { awaitCancellation() }
        }.execute(continuation)

        continuation.awaitCompletion()
        assertEquals(0, continuation.resumes.get())
        assertIs<IllegalStateException>(continuation.failures.single())
        assertTrue(scope.isActive)
    }

    @Test
    fun `a parked handler never completes the event when its scope is cancelled`() {
        val continuation = RecordingContinuation()
        val started = CompletableFuture<Unit>()

        suspendingEventTask(scope) {
            started.complete(Unit)
            parkUntilProcessExit()
        }.execute(continuation)
        started.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)

        scope.cancel()

        assertFailsWith<TimeoutException> {
            continuation.awaitCompletion(PARKED_MILLIS)
        }
        assertEquals(0, continuation.resumes.get())
        assertTrue(continuation.failures.isEmpty())
    }

    private class RecordingContinuation : Continuation {

        val resumes = AtomicInteger()
        val failures = ConcurrentLinkedQueue<Throwable>()
        private val completion = CompletableFuture<Unit>()

        override fun resume() {
            resumes.incrementAndGet()
            completion.complete(Unit)
        }

        override fun resumeWithException(exception: Throwable) {
            failures.add(exception)
            completion.complete(Unit)
        }

        fun awaitCompletion(timeoutMillis: Long = TIMEOUT_SECONDS * 1000) {
            completion.get(timeoutMillis, TimeUnit.MILLISECONDS)
        }
    }

    private companion object {
        const val TIMEOUT_SECONDS = 20L
        const val PARKED_MILLIS = 500L
    }
}
