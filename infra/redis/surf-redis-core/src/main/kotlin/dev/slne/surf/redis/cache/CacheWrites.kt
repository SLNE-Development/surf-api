package dev.slne.surf.redis.cache

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.reactor.awaitSingle
import reactor.core.publisher.Mono
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sends this cache write, applies its answer to the near cache and returns that answer.
 *
 * A caller that is already cancelled sends nothing. Redis commits a sent write regardless of the
 * caller, so cancelling the caller of a sent write ends only the wait, and the write runs to its
 * end. [discard] drops the affected near entries when that caller is cancelled and when the write
 * fails, because Redis may hold the write while the near cache does not.
 *
 * The late answer of a cancelled write never reaches the near cache through [apply], because Redis
 * may hold a newer value by then. It calls [discard] again, since a read in between may have cached
 * the old value. A cancellation that arrives while [apply] runs is followed by [discard] too.
 *
 * @param apply runs on a Redisson thread
 */
internal suspend fun <T : Any> Mono<T>.awaitAndApply(apply: (T) -> Unit, discard: () -> Unit): T {
    currentCoroutineContext().ensureActive()

    val isCancelled = AtomicBoolean(false)
    val answer = doOnNext { answered ->
        if (!isCancelled.get()) {
            apply(answered)
        }

        if (isCancelled.get()) {
            discard()
        }
    }
        .doOnError { discard() }
        .cache()

    try {
        return answer.awaitSingle()
    } catch (e: CancellationException) {
        isCancelled.set(true)
        discard()
        throw e
    }
}
