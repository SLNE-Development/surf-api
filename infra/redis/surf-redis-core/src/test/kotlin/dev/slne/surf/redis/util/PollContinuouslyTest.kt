@file:OptIn(ExperimentalCoroutinesApi::class)

package dev.slne.surf.redis.util

import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.Test
import org.redisson.api.RStream
import org.redisson.api.stream.StreamMessageId
import org.redisson.api.stream.StreamReadArgs
import org.redisson.misc.CompletableFutureWrapper
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies when [pollContinuously] reads its stream, in virtual time.
 */
class PollContinuouslyTest {

    @Test
    fun `it reads at the start and at once after a wakeup`() = runTest {
        val poll = FakePoll()

        poll.start(this)
        runCurrent()
        assertEquals(expected = 1, actual = poll.reads)

        poll.append(1)
        poll.wake()
        runCurrent()

        assertEquals(expected = 2, actual = poll.reads)
        assertEquals(expected = listOf(1L), actual = poll.received)
        poll.stop()
    }

    @Test
    fun `an entry without a wakeup arrives with the next fallback`() = runTest {
        val poll = FakePoll()
        poll.start(this)
        advanceTimeBy(1.seconds)

        repeat(3) { round ->
            poll.append(1)
            val readsBefore = poll.reads

            advanceTimeBy(15.seconds)
            runCurrent()

            assertEquals(expected = round + 1, actual = poll.received.size)
            assertEquals(expected = readsBefore + 1, actual = poll.reads, "reads per fallback")
        }

        poll.stop()
    }

    @Test
    fun `loops that start together spread their first fallback`() = runTest {
        val polls = List(LOOPS) { FakePoll() }
        val firstFallbacks = HashMap<FakePoll, Long>()

        for (poll in polls) {
            poll.start(this)
        }

        runCurrent()

        repeat(150) {
            advanceTimeBy(100.milliseconds)
            runCurrent()

            for (poll in polls) {
                if (poll.reads == 2) {
                    firstFallbacks.putIfAbsent(poll, testScheduler.currentTime)
                }
            }
        }

        assertEquals(expected = LOOPS, actual = firstFallbacks.size, "loops that fell back in 15 s")
        val times = firstFallbacks.values.toSet()
        assertTrue(times.size > LOOPS / 2, "the loops fell back at only ${times.size} times")

        for (poll in polls) {
            poll.stop()
        }
    }

    @Test
    fun `wakeups during a read lead to exactly one more read`() = runTest {
        val poll = FakePoll()
        val reply = poll.holdNextRead()
        poll.start(this)
        runCurrent()

        repeat(5) { poll.wake() }
        runCurrent()
        assertEquals(expected = 1, actual = poll.reads, "reads while one is in flight")

        reply.complete(emptyMap())
        runCurrent()

        assertEquals(expected = 2, actual = poll.reads)
        poll.stop()
    }

    @Test
    fun `a full batch is followed by the next read at once`() = runTest {
        val poll = FakePoll()
        poll.append(500)

        poll.start(this)
        runCurrent()

        assertEquals(expected = 3, actual = poll.reads)
        assertEquals(expected = (1L..500L).toList(), actual = poll.received)
        poll.stop()
    }

    @Test
    fun `a full batch that moves no cursor is not read again at once`() = runTest {
        val poll = FakePoll(movesCursor = false)
        poll.append(200)

        poll.start(this)
        runCurrent()

        assertEquals(expected = 1, actual = poll.reads)
        poll.stop()
    }

    @Test
    fun `no batch is read while polling is refused and a wakeup reads afterwards`() = runTest {
        val poll = FakePoll()
        poll.isAllowed = false
        poll.append(1)
        poll.start(this)
        advanceTimeBy(40.seconds)
        assertEquals(expected = 0, actual = poll.reads)

        poll.isAllowed = true
        poll.wake()
        runCurrent()

        assertEquals(expected = listOf(1L), actual = poll.received)
        poll.stop()
    }

    @Test
    fun `failed and cancelled reads reach the handler and do not end the loop`() = runTest {
        val poll = FakePoll()
        val failed = poll.holdNextRead()
        poll.start(this)
        runCurrent()
        failed.completeExceptionally(IllegalStateException("The read failed."))
        runCurrent()

        val cancelled = poll.holdNextRead()
        poll.wake()
        runCurrent()
        cancelled.cancel(false)
        runCurrent()

        poll.append(1)
        poll.wake()
        runCurrent()

        assertEquals(expected = 2, actual = poll.failures)
        assertEquals(expected = listOf(1L), actual = poll.received)
        poll.stop()
    }

    @Test
    fun `a handler that throws receives the failure and the loop goes on`() = runTest {
        val poll = FakePoll()
        poll.failingBatches = 1
        poll.append(1)
        poll.start(this)
        runCurrent()
        assertEquals(expected = 1, actual = poll.failures)

        poll.wake()
        runCurrent()

        assertEquals(expected = listOf(1L), actual = poll.received)
        poll.stop()
    }

    @Test
    fun `a loop cancelled during a read drops the reply and reads no more`() = runTest {
        val poll = FakePoll()
        val reply = poll.holdNextRead()
        val job = poll.start(this)
        runCurrent()

        job.cancel()
        reply.complete(mapOf(StreamMessageId(1) to emptyMap()))
        poll.wake()
        advanceTimeBy(60.seconds)

        assertEquals(expected = 1, actual = poll.reads)
        assertEquals(expected = emptyList(), actual = poll.received)
        assertEquals(expected = 0, actual = poll.failures)
        assertNull(job.children.firstOrNull(), "the fallback outlived the loop")
    }

    @Test
    fun `a loop cancelled between two reads reads no more`() = runTest {
        val poll = FakePoll()
        val job = poll.start(this)
        runCurrent()

        job.cancel()
        poll.append(1)
        poll.wake()
        advanceTimeBy(60.seconds)

        assertEquals(expected = 1, actual = poll.reads)
    }

    @Test
    fun `a loop cancelled by its handler reads no further batch`() = runTest {
        val poll = FakePoll()
        poll.append(500)
        poll.cancelsAfterFirstBatch = true

        poll.start(this)
        advanceTimeBy(60.seconds)

        assertEquals(expected = 1, actual = poll.reads)
        assertEquals(expected = 200, actual = poll.received.size)
    }

    /**
     * A poll loop over a mocked stream whose entries are numbered from one.
     */
    private class FakePoll(private val movesCursor: Boolean = true) {
        private val cursorId = AtomicReference(StreamMessageId(0))
        private val wakeups = Channel<Unit>(Channel.CONFLATED)
        private val entries = ArrayList<Long>()
        private var heldReply: CompletableFuture<Map<StreamMessageId, Map<String, String>>>? = null
        private var job: Job? = null

        var reads = 0
        var failures = 0
        var failingBatches = 0
        var isAllowed = true
        var cancelsAfterFirstBatch = false
        val received = ArrayList<Long>()

        private val stream = mockk<RStream<String, String>> {
            every { readAsync(any<StreamReadArgs>()) } answers { CompletableFutureWrapper(read()) }
        }

        fun start(scope: TestScope): Job {
            val started = stream.pollContinuously(
                cursorId = cursorId,
                wakeups = wakeups,
                shouldPoll = { isAllowed },
                dispatcher = StandardTestDispatcher(scope.testScheduler),
            ) {
                onSuccess { batch -> receive(batch.keys) }
                onFailure { failures++ }
            }
            job = started

            return started
        }

        fun stop() {
            job?.cancel()
        }

        fun wake() {
            wakeups.trySend(Unit)
        }

        fun append(count: Int) {
            repeat(count) { entries += entries.size + 1L }
        }

        fun holdNextRead(): CompletableFuture<Map<StreamMessageId, Map<String, String>>> {
            val reply = CompletableFuture<Map<StreamMessageId, Map<String, String>>>()
            heldReply = reply

            return reply
        }

        private fun read(): CompletableFuture<Map<StreamMessageId, Map<String, String>>> {
            reads++

            val held = heldReply

            if (held != null) {
                heldReply = null
                return held
            }

            val batch = entries
                .asSequence()
                .filter { entry -> entry > cursorId.get().id0 }
                .take(200)
                .associate { entry -> StreamMessageId(entry) to emptyMap<String, String>() }

            return CompletableFuture.completedFuture(batch)
        }

        private fun receive(ids: Set<StreamMessageId>) {
            if (failingBatches > 0) {
                failingBatches--
                error("The handler failed.")
            }

            for (id in ids) {
                received += id.id0

                if (movesCursor) {
                    cursorId.set(id)
                }
            }

            if (cancelsAfterFirstBatch) {
                stop()
            }
        }
    }

    private companion object {
        const val LOOPS = 50
    }
}
