package dev.slne.surf.redis.util

import dev.slne.surf.redis.RedisInstance
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.SendChannel
import org.redisson.api.RStream
import org.redisson.api.stream.StreamMessageId
import org.redisson.api.stream.StreamRangeArgs
import org.redisson.api.stream.StreamReadArgs
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlin.time.Duration.Companion.seconds

/**
 * The longest time a poll loop waits for a wakeup before it reads anyway.
 */
private val FALLBACK_INTERVAL = 15.seconds

private const val BATCH_SIZE = 200

/**
 * Returns the id of the latest entry of the stream, or `0-0` when it has none or cannot be read.
 */
internal suspend fun <K : Any, V : Any> RStream<K, V>.fetchLatestStreamId(): StreamMessageId {
    val args = StreamRangeArgs.startId(StreamMessageId.MAX)
        .endId(StreamMessageId.MIN)
        .count(1)

    return try {
        rangeReversedAsync(args).awaitReply()?.keys?.firstOrNull() ?: StreamMessageId(0, 0)
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        StreamMessageId(0, 0)
    }
}

/**
 * Reads the entries that follow [cursorId] and hands each batch to [handler], one read at a time,
 * until the returned job is cancelled.
 *
 * The loop reads when it starts, after a signal on [wakeups] and every 15 seconds, the first of
 * these times at a random point within them, so that loops started together do not read together.
 * A batch of 200 entries that moved [cursorId] is followed by the next read at once.
 *
 * A read that fails, also because Redisson cancelled its future, reaches [handler] as a failure and
 * does not end the loop. A loop that is cancelled during a read drops the reply.
 *
 * @param wakeups a conflated channel, so that the signals that arrive during a read lead to one
 * more read
 * @param shouldPoll whether to read; a signal that arrives while it is `false` is dropped
 * @param dispatcher runs the loop and [handler]
 * @param handler moves [cursorId] past the entries it processed
 */
internal fun <K : Any, V : Any> RStream<K, V>.pollContinuously(
    cursorId: AtomicReference<StreamMessageId>,
    wakeups: Channel<Unit>,
    shouldPoll: () -> Boolean = { true },
    dispatcher: CoroutineDispatcher = RedisInstance.instance.redissonExecutorService
        .asCoroutineDispatcher(),
    handler: Result<Map<StreamMessageId, Map<K, V>>>.() -> Unit,
): Job {
    return detachedScope.launch(dispatcher) {
        launch { signalFallback(wakeups) }
        wakeups.trySend(Unit)

        while (true) {
            wakeups.receive()
            var hasMore = true

            while (hasMore && shouldPoll()) {
                hasMore = readBatch(cursorId, handler)
            }
        }
    }
}

private suspend fun signalFallback(wakeups: SendChannel<Unit>) {
    delay(FALLBACK_INTERVAL * Random.nextDouble())

    while (true) {
        wakeups.trySend(Unit)
        delay(FALLBACK_INTERVAL)
    }
}

/**
 * Reads one batch after [cursorId] and hands it, or the failure of the read, to [handler].
 *
 * @return whether the stream may hold further entries: the batch was full and moved [cursorId]
 */
private suspend fun <K : Any, V : Any> RStream<K, V>.readBatch(
    cursorId: AtomicReference<StreamMessageId>,
    handler: Result<Map<StreamMessageId, Map<K, V>>>.() -> Unit,
): Boolean {
    currentCoroutineContext().ensureActive()
    val cursor = cursorId.get()

    try {
        val args = StreamReadArgs.greaterThan(cursor).count(BATCH_SIZE)
        val batch = readAsync(args).awaitReply().orEmpty()

        if (batch.isNotEmpty()) {
            handler(Result.success(batch))
        }

        return batch.size >= BATCH_SIZE && cursorId.get() != cursor
    } catch (e: Throwable) {
        currentCoroutineContext().ensureActive()
        handler(Result.failure(e))

        return false
    }
}
