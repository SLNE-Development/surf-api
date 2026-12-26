package dev.slne.surf.redis.util

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.await
import org.redisson.api.RFuture

/**
 * Awaits the reply to a Redis command.
 *
 * A cancelled caller never gets the reply. [await] alone returns a reply that has already arrived
 * without checking for cancellation.
 *
 * @return the reply, or `null` when there is none
 */
internal suspend fun <T> RFuture<T>.awaitReply(): T? {
    val reply = await()
    currentCoroutineContext().ensureActive()

    return reply
}

/**
 * Awaits the reply to a command that always has one, like [awaitReply].
 *
 * @throws NoSuchElementException if there is no reply
 */
internal suspend fun <T> RFuture<T>.awaitPresentReply(): T & Any {
    return awaitReply() ?: throw NoSuchElementException("Redis sent no reply.")
}
