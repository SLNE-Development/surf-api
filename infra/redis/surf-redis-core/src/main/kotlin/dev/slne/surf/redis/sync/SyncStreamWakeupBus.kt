package dev.slne.surf.redis.sync

import com.github.benmanes.caffeine.cache.Caffeine
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.util.awaitPresentReply
import dev.slne.surf.redis.util.awaitReply
import dev.slne.surf.redis.util.detachedScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.future.await
import org.redisson.client.codec.StringCodec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Wakes the poll loops of the sync structures and caches of one [RedisApi] through a Pub/Sub
 * channel.
 *
 * A wakeup names a stream and the origin that appended to it. A sync structure publishes it after
 * Redis answered its write; a cache write publishes it from its Lua script.
 */
internal class SyncStreamWakeupBus private constructor(
    private val api: RedisApi,
) {
    companion object {
        private val log = logger()

        private const val CHANNEL = "surf-redis:sync:wakeup"
        private const val MESSAGE_DELIMITER = '\u0000'

        private val byApi = Caffeine.newBuilder()
            .weakKeys()
            .weakValues()
            .build<RedisApi, SyncStreamWakeupBus>()

        fun getInstance(api: RedisApi): SyncStreamWakeupBus {
            return byApi.get(api) {
                SyncStreamWakeupBus(
                    it,
                )
            }
        }
    }

    private class Subscriber(
        val originId: String,
        val wakeups: SendChannel<Unit>,
    )

    private val topic by lazy {
        api.rawRedisson.getTopic(CHANNEL, StringCodec.INSTANCE)
    }

    private val subscribers = ConcurrentHashMap<String, CopyOnWriteArrayList<Subscriber>>()

    private val listenerId: Deferred<Int> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        detachedScope.async(start = CoroutineStart.UNDISPATCHED) {
            topic.addListenerAsync(String::class.java) { _, message -> handleWakeup(message) }
                .awaitPresentReply()
        }
    }

    /**
     * Subscribes to the wakeup channel, once for all callers, and returns when Redis confirmed it.
     */
    suspend fun subscribe() {
        listenerId.await()
    }

    /**
     * Sends a signal to [wakeups] for every wakeup of [streamKey], on behalf of the loop with
     * [originId].
     *
     * Wakeups [publish]ed with the same [originId] send nothing.
     *
     * The topic listener stays while anything is registered, so a structure or cache registers only
     * when it is initialized. Until then the [RedisApi] holds it weakly, and a collected one never
     * unregisters.
     */
    fun register(streamKey: String, originId: String, wakeups: SendChannel<Unit>) {
        subscribers.computeIfAbsent(streamKey) {
            CopyOnWriteArrayList()
        }.add(Subscriber(originId, wakeups))
    }

    /**
     * Removes [wakeups] and, with the last registration of this bus, the topic listener, through
     * which the shared client would keep the [RedisApi] reachable.
     *
     * The bus receives no wakeups afterwards. Loops only unregister when their [RedisApi]
     * disconnects. A failed subscription added no listener and leaves nothing to remove.
     */
    suspend fun unregister(streamKey: String, wakeups: SendChannel<Unit>) {
        val streamSubscribers = subscribers[streamKey] ?: return

        streamSubscribers.removeIf { subscriber -> subscriber.wakeups === wakeups }

        if (streamSubscribers.isEmpty()) {
            subscribers.remove(streamKey, streamSubscribers)
        }

        if (subscribers.isNotEmpty()) return

        val id = try {
            listenerId.await()
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            return
        }

        topic.removeListenerAsync(id).awaitReply()
    }

    /**
     * Wakes every subscriber of [streamKey], in this process and in others, except the one
     * registered with [originId]: that structure already knows about its write through the Lua
     * result.
     *
     * The command is issued on the calling thread before this returns. A failure is logged at fine
     * level; the subscribers then read the write with their next fallback.
     */
    fun publish(streamKey: String, originId: String) {
        val message = buildString(streamKey.length + originId.length + 1) {
            append(streamKey)
            append(MESSAGE_DELIMITER)
            append(originId)
        }

        detachedScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                topic.publishAsync(message).await()
            } catch (e: Exception) {
                log.atFine()
                    .withCause(e)
                    .log("Failed to publish sync stream wakeup for '$streamKey'")
            }
        }
    }

    private fun handleWakeup(message: String) {
        val delimiter = message.lastIndexOf(MESSAGE_DELIMITER)

        if (delimiter <= 0 || delimiter == message.lastIndex) {
            return
        }

        val origin = message.substring(delimiter + 1)

        val streamKey = message.substring(0, delimiter)
        val streamSubscribers = subscribers[streamKey] ?: return

        for (subscriber in streamSubscribers) {
            if (subscriber.originId != origin) {
                subscriber.wakeups.trySend(Unit)
            }
        }
    }
}
