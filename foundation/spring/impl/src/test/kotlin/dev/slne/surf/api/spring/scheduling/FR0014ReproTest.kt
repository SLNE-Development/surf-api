package dev.slne.surf.api.spring.scheduling

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.time.*
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * FR-0014: a schedule of at most one millisecond never suspends, so a task that does not suspend
 * itself cannot be cancelled.
 *
 * Each test cancels the task from its tenth run. A scheduler that either waits between runs or
 * checks for cancellation stops there; the spin guard ends a scheduler that does neither.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class FR0014ReproTest {

    @Test
    fun `a sub-millisecond fixed delay suspends between runs or observes cancellation`() = runTest {
        val schedule = TaskSchedule.FixedDelay(Duration.ZERO, Duration.ofNanos(500_000))
        val clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC)

        val runs = countRunsUntilGuard(schedule, clock)

        assertTrue(runs <= CANCEL_AT_RUN, "A fixed delay of 0.5 ms ran $runs times in one step")
    }

    @Test
    fun `a sub-millisecond fixed rate suspends between runs or observes cancellation`() = runTest {
        val schedule = TaskSchedule.FixedRate(Duration.ZERO, Duration.ofNanos(500_000))
        val clock = TickingClock(Duration.ofNanos(500_000))

        val runs = countRunsUntilGuard(schedule, clock)

        assertTrue(runs <= CANCEL_AT_RUN, "A fixed rate of 0.5 ms ran $runs times in one step")
    }

    private fun TestScope.countRunsUntilGuard(schedule: TaskSchedule, clock: Clock): Int {
        val scheduling = PluginScheduling("fr-0014", backgroundScope, clock)
        var runs = 0
        lateinit var job: ScheduledJob

        job = scheduling.launch(EmptyCoroutineContext, schedule, "spin") {
            runs++
            if (runs == CANCEL_AT_RUN) {
                job.cancel(mayInterruptIfRunning = false)
            }
            check(runs < SPIN_GUARD) { "spin guard" }
        }
        runCurrent()

        return runs
    }

    private companion object {
        const val CANCEL_AT_RUN = 10
        const val SPIN_GUARD = 2_000
    }
}

/**
 * A clock that moves forward by [tick] on every read, like a run that takes [tick] to execute.
 */
private class TickingClock(private val tick: Duration) : Clock() {

    private val nanos = AtomicLong()

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this

    override fun instant(): Instant {
        return EPOCH.plusNanos(nanos.getAndAdd(tick.toNanos()))
    }

    private companion object {
        val EPOCH: Instant = Instant.parse("2026-01-01T00:00:00Z")
    }
}
