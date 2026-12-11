package dev.slne.surf.api.paper.coroutine

import kotlinx.coroutines.currentCoroutineContext
import kotlin.coroutines.ContinuationInterceptor

/**
 * Suspends for [ticks] server ticks and resumes on the dispatcher the caller runs on.
 *
 * Unlike `delay(ticks.ticks)`, which waits wall-clock time, a lagging server stretches this wait.
 * It counts ticks of the scheduler that owns the current coroutine context, as a task scheduled
 * with Paper's `runDelayed` does:
 *
 * - [PaperDispatchers.main]: the global scheduler, which runs on the server thread, on Folia the
 *   global region.
 * - [PaperDispatchers.region]: the scheduler of the region that owns the chunk.
 * - [PaperDispatchers.entity]: the scheduler of the entity.
 * - Any other dispatcher, such as `Dispatchers.Default`: the global scheduler of the plugin the
 *   coroutine belongs to.
 *
 * The wait ends when the scheduler has run [ticks] ticks after the call. It is cancelled with a
 * `CancellationException` when the plugin is disabled or the entity is removed. A wait before the
 * plugin is enabled starts when it enables.
 *
 * A lifecycle hook must not wait for ticks: no tick passes while the hook blocks the thread that
 * ticks the server.
 *
 * @param ticks the number of ticks to wait; `0` returns without suspending
 * @throws IllegalArgumentException if [ticks] is negative
 * @throws IllegalStateException if the dispatcher owns no scheduler and the calling coroutine does
 * not belong to a plugin that runs on surf-api
 */
suspend fun delayTicks(ticks: Int) {
    require(ticks >= 0) { "ticks must not be negative: $ticks" }

    if (ticks == 0) return

    val context = currentCoroutineContext()
    val interceptor = context[ContinuationInterceptor]

    if (interceptor is TickDelayDispatcher) {
        interceptor.delayTicks(ticks)

        return
    }

    val dispatchers = context[PaperDispatchersElement]?.dispatchers
        ?: error(
            "delayTicks needs a coroutine of a surf plugin, such as one of its scope or its hooks",
        )

    check(dispatchers is PluginDispatchers) { "delayTicks needs surf-api's own PaperDispatchers" }

    dispatchers.delayTicksOnGlobalRegion(ticks)
}

/**
 * A dispatcher that knows which scheduler counts the ticks of the coroutines it runs.
 */
internal interface TickDelayDispatcher {

    /**
     * Suspends for [ticks] ticks of the scheduler this dispatcher runs on.
     */
    suspend fun delayTicks(ticks: Int)
}
