package dev.slne.surf.api.minestom.coroutine

import kotlinx.coroutines.*
import net.minestom.server.ServerProcess
import net.minestom.server.thread.Acquirable
import net.minestom.server.thread.AcquirableSource
import kotlin.coroutines.CoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * The nominal duration of this many server ticks, 50 ms each, as on Paper.
 *
 * It is wall-clock time: a server that lags runs fewer ticks in it. Use [delayTicks] to wait for
 * ticks that really pass.
 */
val Int.ticks: Duration get() = (this * MILLIS_PER_TICK).milliseconds

private const val MILLIS_PER_TICK = 50L

fun ServerProcess.launch(
    context: CoroutineContext = MinestomDispatchers.Main,
    start: CoroutineStart = CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
): Job {
    if (!minestomScope.isActive) {
        return Job()
    }

    return minestomScope.launch(context, start, block)
}

@Suppress("UnstableApiUsage")
suspend fun <T, R> AcquirableSource<T>.asyncSuspend(block: (T) -> R): R {
    return acquirable().asyncSuspend(block)
}

/**
 * Runs [block] with the element while the thread owning it is held, on the IO dispatcher.
 *
 * [block] may return `null` when [R] is nullable.
 */
@Suppress("UnstableApiUsage")
suspend fun <T, R> Acquirable<T>.asyncSuspend(block: (T) -> R): R {
    val acquire = this

    return withContext(Dispatchers.IO) {
        var result: Any? = UNSET
        acquire.sync { element ->
            result = block.invoke(element)
        }

        check(result !== UNSET) { "Acquirable did not run the block" }
        @Suppress("UNCHECKED_CAST")
        result as R
    }
}

private val UNSET = Any()
