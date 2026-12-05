package dev.slne.surf.api.paper.server.time

import dev.slne.surf.api.paper.coroutine.ticks
import dev.slne.surf.api.paper.server.coroutine.surfDispatchers
import dev.slne.surf.api.paper.server.time.TimeHandler.MAX_STEPS
import dev.slne.surf.api.paper.time.TimeSkipResult
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.bukkit.World
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.time.Duration

/**
 * Runs smooth time skips, at most one per world.
 *
 * A skip writes absolute world times on `surfDispatchers.main` in a step count fixed before the
 * first write, so it ends even when the world ignores a write. The world is released when the skip
 * ends, fails or is cancelled.
 *
 * A world without a world clock is not checked up front: `World.getDefaultClock` is missing on
 * older 26.3 builds, and newer builds reject the first write with an `IllegalArgumentException`.
 */
object TimeHandler {
    private const val MAX_TIME_PER_DEFAULT_STEP = 100L
    private const val MAX_STEPS = Int.MAX_VALUE.toLong()
    private val skippingWorlds: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    /**
     * Skips the time [timeToAdd] computes for [world], spread over [duration].
     *
     * [timeToAdd] runs on `surfDispatchers.main` after the world is marked as skipping. A `null`
     * [duration] adds at most 100 world ticks per step.
     */
    suspend fun skipTimeSmoothly(
        world: World,
        duration: Duration?,
        timeToAdd: (World) -> Long,
    ): TimeSkipResult {
        if (duration != null) {
            require(duration.isFinite() && !duration.isNegative()) {
                "The duration of a time skip must be finite and not negative: $duration."
            }
        }

        return skip(
            world,
            timeToAdd,
            stepCount = { addedTime -> stepCount(addedTime, duration) },
        )
    }

    /**
     * Skips [timeToAdd] world ticks in [steps] steps, or in fewer when [timeToAdd] is smaller.
     */
    suspend fun skipInSteps(world: World, timeToAdd: Long, steps: Long): TimeSkipResult {
        return skip(world, timeToAdd = { timeToAdd }, stepCount = { steps })
    }

    private suspend fun skip(
        world: World,
        timeToAdd: (World) -> Long,
        stepCount: (Long) -> Long,
    ): TimeSkipResult {
        if (!skippingWorlds.add(world.uid)) return TimeSkipResult.ALREADY_SKIPPING

        try {
            withContext(surfDispatchers.main) {
                val start = world.fullTime
                val addedTime = timeToAdd(world)
                require(addedTime >= 0) { "The time to add must not be negative: $addedTime." }
                require(addedTime <= Long.MAX_VALUE - start) {
                    "A time skip of $addedTime ticks overflows the world time $start."
                }

                advance(world, start, addedTime, stepCount(addedTime))
            }
        } finally {
            skippingWorlds.remove(world.uid)
        }

        return TimeSkipResult.SUCCESS
    }

    private fun stepCount(timeToAdd: Long, duration: Duration?): Long {
        if (duration == null) return ceilDiv(timeToAdd, MAX_TIME_PER_DEFAULT_STEP)

        return ceil(duration / 1.ticks).toLong()
    }

    private fun ceilDiv(dividend: Long, divisor: Long): Long {
        val quotient = dividend / divisor

        return if (dividend % divisor == 0L) quotient else quotient + 1
    }

    /**
     * Writes `start + timeToAdd * step / steps` for every step, with the multiplication split so it
     * cannot overflow while the step count stays at most [MAX_STEPS].
     */
    private suspend fun advance(world: World, start: Long, timeToAdd: Long, requestedSteps: Long) {
        val steps = requestedSteps.coerceIn(1, timeToAdd.coerceIn(1, MAX_STEPS))
        val baseStep = timeToAdd / steps
        val remainder = timeToAdd % steps

        for (step in 1..steps) {
            world.fullTime = start + baseStep * step + remainder * step / steps

            if (step < steps) {
                delay(1.ticks)
            }
        }
    }
}
