package dev.slne.surf.api.paper.coroutine

import kotlinx.coroutines.Dispatchers
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

class LifecycleLoopTest {

    @Test
    fun `a selection never stands in after a concurrent one latched the loss`() {
        val isStanding = AtomicBoolean(true)
        val predicateReached = CountDownLatch(1)
        val predicateRelease = CountDownLatch(1)
        var firstSelector: Thread? = null
        val loop = LifecycleLoop(
            owner = Any(),
            dispatcher = Dispatchers.Unconfined,
            thread = Thread.currentThread(),
            isStandingIn = {
                if (Thread.currentThread() === firstSelector) {
                    predicateReached.countDown()
                    predicateRelease.await(TIMEOUT, TimeUnit.MILLISECONDS)
                    true
                } else {
                    isStanding.get()
                }
            },
            runsRegionsAndEntities = false,
        )
        val firstResult = AtomicBoolean()
        val secondResult = AtomicBoolean(true)

        val first = thread(start = false) { firstResult.set(loop.standsInForMain()) }
        firstSelector = first
        first.start()
        assertTrue(predicateReached.await(TIMEOUT, TimeUnit.MILLISECONDS))

        isStanding.set(false)
        val second = thread { secondResult.set(loop.standsInForMain()) }
        awaitFinishedOrBlocked(second)
        val hasLatchedDuringFirst = !second.isAlive

        predicateRelease.countDown()
        first.join(TIMEOUT)
        second.join(TIMEOUT)

        assertFalse(first.isAlive || second.isAlive, "a selection hung")
        assertFalse(
            hasLatchedDuringFirst && firstResult.get(),
            "the first selection stood in after the second latched the loss",
        )
        assertFalse(secondResult.get())
        assertFalse(loop.standsInForMain())
    }

    private fun awaitFinishedOrBlocked(thread: Thread) {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIMEOUT)

        while (thread.isAlive && thread.state != Thread.State.BLOCKED) {
            if (System.nanoTime() > deadline) fail("the second selection neither ended nor blocked")

            Thread.onSpinWait()
        }
    }

    private companion object {
        const val TIMEOUT = 5_000L
    }
}
