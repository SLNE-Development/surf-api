package dev.slne.surf.api.minestom.coroutine

import dev.slne.surf.api.minestom.extension.SchedulerManager
import kotlinx.coroutines.*
import net.minestom.server.entity.Entity
import net.minestom.server.timer.Scheduler
import net.minestom.server.timer.Task
import net.minestom.server.timer.TaskSchedule
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Runs [block] on the entity's own scheduler at the next tick and resumes with its result.
 *
 * The scheduler of an entity is only processed while the entity is in an instance and not removed.
 * If the entity is removed before [block] ran, [block] never runs and the call is cancelled with a
 * [CancellationException]; the removal is detected on the next ticks of the global scheduler.
 *
 * @throws IllegalStateException if the entity is removed or not in an instance when called
 * @throws CancellationException if the entity is removed before [block] ran
 */
suspend fun <T : Entity, R> T.withEntity(block: (T) -> R): R {
    return awaitOnScheduler(
        schedule = { scheduler, task -> scheduler.scheduleNextTick(task) },
        block = block,
    )
}

/**
 * Suspends for [ticks] ticks of the entity's own scheduler.
 *
 * The scheduler of an entity only counts ticks while the entity is in an instance and not removed.
 * The caller resumes on its own dispatcher. Use [delayTicks] without a receiver to count ticks of
 * the server scheduler instead.
 *
 * @param ticks the number of ticks to wait; `0` returns without suspending
 * @throws IllegalArgumentException if [ticks] is negative
 * @throws IllegalStateException if the entity is removed or not in an instance when called
 * @throws CancellationException if the entity is removed before the ticks passed
 */
suspend fun Entity.delayTicks(ticks: Int) {
    require(ticks >= 0) { "ticks must not be negative: $ticks" }

    if (ticks == 0) return

    awaitOnScheduler(
        schedule = { scheduler, task ->
            scheduler.scheduleTask(task, TaskSchedule.tick(ticks), TaskSchedule.stop())
        },
        block = { },
    )
}

private suspend fun <T : Entity, R> T.awaitOnScheduler(
    schedule: (Scheduler, Runnable) -> Task,
    block: (T) -> R,
): R {
    check(!isRemoved) { "Cannot run on a removed entity: $this" }
    checkNotNull(instance) { "Cannot run on an entity without an instance: $this" }

    return suspendCancellableCoroutine { continuation ->
        val entity = this
        val claimed = AtomicBoolean(false)

        val removalWatch = SchedulerManager.scheduleTask(
            {
                if (entity.isRemoved && claimed.compareAndSet(false, true)) {
                    continuation.cancel(
                        CancellationException("Entity was removed before the task ran: $entity"),
                    )
                }
            },
            TaskSchedule.tick(1),
            TaskSchedule.tick(1),
        )
        val task = Runnable {
            if (!claimed.compareAndSet(false, true)) return@Runnable

            removalWatch.cancel()

            try {
                continuation.resume(block(entity))
            } catch (throwable: Throwable) {
                continuation.resumeWithException(throwable)
            }
        }
        val entityTask = schedule(entity.scheduler(), task)
        continuation.invokeOnCancellation {
            removalWatch.cancel()
            entityTask.cancel()
        }
    }
}

/**
 * Runs [block] for every entity on its own scheduler, see [withEntity], and collects the results in
 * the order of the entities.
 *
 * @throws IllegalStateException if an entity is removed or not in an instance when called
 * @throws CancellationException if an entity is removed before its task ran
 */
suspend fun <T : Entity, R> Collection<T>.withEntities(block: (T) -> R): List<R> {
    return coroutineScope {
        map { entity -> async { entity.withEntity(block) } }.awaitAll()
    }
}
