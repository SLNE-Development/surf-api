package dev.slne.surf.redis.sync

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Counts operations that are in flight and stamps every change of that count.
 *
 * [begin] opens a [Slot] that counts until it is closed. [isQuietSince] holds when no slot is open
 * and none opened or closed since the [stamp] was taken.
 */
internal class InFlightCounter {
    private val inFlight = AtomicInteger(0)
    private val activity = AtomicLong(0L)

    /**
     * Returns the current activity count, to pass to [isQuietSince] later.
     */
    fun stamp(): Long = activity.get()

    /**
     * Returns whether no slot is open and none opened or closed since [stamp].
     */
    fun isQuietSince(stamp: Long): Boolean {
        return inFlight.get() == 0 && activity.get() == stamp
    }

    /**
     * Counts one operation as in flight until the returned slot is closed.
     */
    fun begin(): Slot {
        inFlight.incrementAndGet()
        activity.incrementAndGet()

        return Slot()
    }

    inner class Slot : AutoCloseable {
        private val closed = AtomicBoolean(false)

        /**
         * Ends the operation. Closing a slot more than once has no further effect.
         */
        override fun close() {
            if (closed.compareAndSet(false, true)) {
                inFlight.decrementAndGet()
                activity.incrementAndGet()
            }
        }
    }
}
