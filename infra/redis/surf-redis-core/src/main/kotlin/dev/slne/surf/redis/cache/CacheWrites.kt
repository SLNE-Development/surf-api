package dev.slne.surf.redis.cache

import dev.slne.surf.redis.util.detachedScope
import kotlinx.coroutines.*
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sends a cache write, applies its answer to the near cache and returns that answer.
 *
 * A caller that is already cancelled sends nothing. Redis commits a sent write regardless of the
 * caller, so cancelling the caller of a sent write ends only the wait, and the write runs to its
 * end. [discard] drops the affected near entries when that caller is cancelled and when the write
 * fails, because Redis may hold the write while the near cache does not.
 *
 * The answer to a cancelled caller's write never reaches the near cache through [apply], even when
 * the caller has not resumed yet, because Redis may hold a newer value by then. When that answer
 * arrives, [discard] runs again, since a read in between may have cached the old value. A
 * cancellation that arrives while [apply] runs is followed by [discard] too.
 *
 * @param write starts on the calling thread and runs in [detachedScope]
 * @param apply runs on the thread on which [write] returns: usually a Redisson thread, but the
 * calling thread when the reply is already there
 */
internal suspend fun <T : Any> writeAndApply(
    write: suspend () -> T,
    apply: (T) -> Unit,
    discard: () -> Unit,
): T {
    val caller = currentCoroutineContext()
    caller.ensureActive()

    val answer = detachedScope.async(start = CoroutineStart.UNDISPATCHED) {
        try {
            val answered = write()

            if (caller.isActive) {
                apply(answered)
            }

            if (!caller.isActive) {
                discard()
            }

            answered
        } catch (e: Throwable) {
            discard()
            throw e
        }
    }

    try {
        val answered = answer.await()
        caller.ensureActive()

        return answered
    } catch (e: CancellationException) {
        discard()
        throw e
    }
}
