package dev.slne.surf.redis.util

import org.junit.jupiter.api.Test
import reactor.core.Disposable
import reactor.core.Disposables
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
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

    @Test
    fun `a handle tracked after the disposal is disposed once`() {
        val component = TrackingComponent()
        val handle = Handle(hash = VISITED_FIRST)
        component.dispose()

        component.track(handle)

        assertEquals(1, handle.disposals.get())
    }

    @Test
    fun `a handle added behind the running disposal is disposed once`() {
        val disposals = disposalsOfHandleTrackedDuringDisposal(
            earlyHash = VISITED_LAST,
            lateHash = VISITED_FIRST,
        )

        assertEquals(1, disposals)
    }

    @Test
    fun `a handle added ahead of the running disposal is disposed once`() {
        val disposals = disposalsOfHandleTrackedDuringDisposal(
            earlyHash = VISITED_FIRST,
            lateHash = VISITED_LAST,
        )

        assertEquals(1, disposals)
    }

    /**
     * Tracks a late handle on another thread while the component disposes an early one.
     *
     * The tracking thread adds the late handle while the early one is being disposed, and takes it
     * back only after the disposal disposed it or returned. The hashes fix the order in which the
     * disposal visits the handles. A third handle sits between the two, because an iterator looks
     * one handle ahead.
     *
     * @return how often the late handle was disposed
     */
    private fun disposalsOfHandleTrackedDuringDisposal(earlyHash: Int, lateHash: Int): Int {
        val adding = CountDownLatch(1)
        val disposing = CountDownLatch(1)
        val added = CountDownLatch(1)
        val takeBack = CountDownLatch(1)
        val tracked = CountDownLatch(1)
        val trackerHashes = AtomicInteger()
        val component = TrackingComponent()
        lateinit var tracker: Thread

        val early = Handle(
            hash = earlyHash,
            onDispose = {
                disposing.countDown()
                added.awaitStep()
            },
        )
        val late = Handle(
            hash = lateHash,
            onHash = {
                if (Thread.currentThread() == tracker) {
                    when (trackerHashes.incrementAndGet()) {
                        1 -> {
                            adding.countDown()
                            disposing.awaitStep()
                        }

                        2 -> {
                            added.countDown()
                            takeBack.awaitStep()
                        }
                    }
                }
            },
            onDispose = {
                if (Thread.currentThread() != tracker) {
                    takeBack.countDown()
                    tracked.awaitStep()
                }
            },
        )

        component.track(early)
        component.track(Handle(hash = VISITED_SECOND))
        tracker = thread(start = false) {
            component.track(late)
            tracked.countDown()
        }
        tracker.start()
        adding.awaitStep()

        component.dispose()
        takeBack.countDown()
        tracked.awaitStep()

        return late.disposals.get()
    }

    private fun CountDownLatch.awaitStep() {
        check(await(5, TimeUnit.SECONDS)) { "The other thread never reached its step." }
    }

    /**
     * A handle with a fixed hash code that reports its hashing and its first disposal.
     */
    private class Handle(
        private val hash: Int,
        private val onHash: () -> Unit = {},
        private val onDispose: () -> Unit = {},
    ) : Disposable {
        val disposals = AtomicInteger()

        override fun dispose() {
            if (disposals.getAndIncrement() == 0) {
                onDispose()
            }
        }

        override fun hashCode(): Int {
            onHash()

            return hash
        }
    }

    private class TrackingComponent : DisposableAware() {
        fun track(handle: Disposable) {
            trackDisposable(handle)
        }

        override fun dispose0() = Unit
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
        const val VISITED_FIRST = 1
        const val VISITED_SECOND = 3
        const val VISITED_LAST = 5
    }
}
