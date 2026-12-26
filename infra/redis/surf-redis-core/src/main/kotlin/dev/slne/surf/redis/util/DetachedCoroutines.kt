package dev.slne.surf.redis.util

import dev.slne.surf.api.common.util.logger
import kotlinx.coroutines.*
import kotlinx.coroutines.future.asCompletableFuture
import reactor.core.publisher.Mono

private val log = logger()

/**
 * The scope of the Redis work that does not end with its caller: shared script loads, cache writes,
 * fire-and-forget commands, the wakeup subscription and the poll loops.
 *
 * It is never cancelled. A coroutine of it that is started undispatched runs on its calling thread
 * until it suspends, and resumes on the thread that completes what it waits for.
 */
internal val detachedScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

/**
 * Runs [command], which nothing waits for, and logs [failureMessage] when it fails.
 *
 * The async client reports a failure by throwing at the call or through the future it returns. Both
 * are logged when [command] makes the call and awaits the future.
 */
internal fun launchLogged(failureMessage: () -> String, command: suspend () -> Unit) {
    detachedScope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            command()
        } catch (e: Exception) {
            log.atWarning()
                .withCause(e)
                .log(failureMessage())
        }
    }
}

/**
 * Returns a [Mono] that runs [block] once per subscription and emits its result, for the parts
 * that still use Reactor.
 *
 * [block] starts on the subscribing thread before `subscribe` returns, even when that thread runs
 * an unconfined coroutine. Cancelling the subscription cancels [block].
 */
internal fun <T : Any> monoOf(block: suspend () -> T): Mono<T> {
    return Mono.fromFuture {
        detachedScope.async(start = CoroutineStart.UNDISPATCHED) { block() }.asCompletableFuture()
    }
}
