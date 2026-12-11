package dev.slne.surf.api.minestom.coroutine

import dev.slne.surf.api.minestom.extension.SchedulerManager
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import net.minestom.server.timer.TaskSchedule
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.resume

/**
 * Suspends for [ticks] ticks of the server scheduler.
 *
 * Unlike `delay(ticks.ticks)`, which waits wall-clock time, a lagging server stretches this wait.
 * A coroutine on [MinestomDispatchers.Main] resumes on the tick that ends the wait; any other
 * coroutine resumes on its own dispatcher.
 *
 * Minestom has no dispatcher that owns an entity, so every coroutine counts ticks of the server
 * scheduler. Use [net.minestom.server.entity.Entity.delayTicks] to count ticks of an entity's own
 * scheduler.
 *
 * No tick passes while the server starts or stops, so a lifecycle hook must not wait for it.
 *
 * @param ticks the number of ticks to wait; `0` returns without suspending
 * @throws IllegalArgumentException if [ticks] is negative
 */
@OptIn(ExperimentalCoroutinesApi::class)
suspend fun delayTicks(ticks: Int) {
    require(ticks >= 0) { "ticks must not be negative: $ticks" }

    if (ticks == 0) return

    val isOnMain = currentCoroutineContext()[ContinuationInterceptor] === MinestomDispatchers.Main

    suspendCancellableCoroutine { continuation ->
        val task = SchedulerManager.scheduleTask(
            {
                if (isOnMain) {
                    with(continuation) { MinestomDispatchers.Main.resumeUndispatched(Unit) }
                } else {
                    continuation.resume(Unit)
                }
            },
            TaskSchedule.tick(ticks),
            TaskSchedule.stop(),
        )

        continuation.invokeOnCancellation { task.cancel() }
    }
}
