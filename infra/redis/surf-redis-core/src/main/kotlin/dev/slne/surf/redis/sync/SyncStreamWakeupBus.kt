package dev.slne.surf.redis.sync

import com.github.benmanes.caffeine.cache.Caffeine
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisApi
import org.redisson.client.codec.StringCodec
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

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
        val sink: Sinks.Many<Unit>,
    )

    private val topic by lazy {
        api.rawRedissonReactive.getTopic(CHANNEL, StringCodec.INSTANCE)
    }

    private val subscribers = ConcurrentHashMap<String, CopyOnWriteArrayList<Subscriber>>()

    private val listenerId: Mono<Int> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        topic.addListener(String::class.java) { _, message ->
            handleWakeup(message)
        }
            .cache()
    }

    fun init(): Mono<Void> = listenerId.then()

    /**
     * Creates a wakeup sink, which receives wakeups after [register].
     */
    fun createSink(): Sinks.Many<Unit> {
        return Sinks.many()
            .multicast()
            .directBestEffort()
    }

    /**
     * Registers [sink] for [streamKey] on behalf of the structure with [originId].
     *
     * The sink is not woken by wakeups [publish]ed with the same [originId].
     *
     * The topic listener stays while any sink is registered, so a structure registers its sink
     * only when it is initialized. Until then the [RedisApi] holds the structure weakly, and a
     * collected structure never unregisters its sink.
     */
    fun register(streamKey: String, originId: String, sink: Sinks.Many<Unit>) {
        subscribers.computeIfAbsent(streamKey) {
            CopyOnWriteArrayList()
        }.add(Subscriber(originId, sink))
    }

    /**
     * Completes [sink] and, with the last sink of this bus, removes the topic listener, through
     * which the shared client would keep the [RedisApi] reachable.
     *
     * The bus receives no wakeups afterwards. Sinks are only unregistered when their [RedisApi]
     * disconnects. A failed subscription added no listener and leaves nothing to remove.
     *
     * @return the removal of the topic listener, which runs on subscription
     */
    fun unregister(streamKey: String, sink: Sinks.Many<Unit>): Mono<Void> {
        val streamSubscribers = subscribers[streamKey] ?: return Mono.empty()

        streamSubscribers.removeIf { subscriber -> subscriber.sink === sink }
        sink.tryEmitComplete()

        if (streamSubscribers.isEmpty()) {
            subscribers.remove(streamKey, streamSubscribers)
        }

        if (subscribers.isNotEmpty()) return Mono.empty()

        return listenerId
            .onErrorComplete()
            .flatMap { id -> topic.removeListener(id) }
    }

    /**
     * Wakes the poll that reads [sink].
     *
     * A sink rejects a wakeup while another thread emits on it. The wakeup is retried until the
     * sink accepts it, because the poll that the other emission starts may read the stream before
     * the write behind this wakeup.
     */
    fun wake(sink: Sinks.Many<Unit>) {
        while (sink.tryEmitNext(Unit) == Sinks.EmitResult.FAIL_NON_SERIALIZED) {
            Thread.yield()
        }
    }

    /**
     * Wakes every subscriber of [streamKey], in this process and in others, except the one
     * registered with [originId]: that structure already knows about its write through the Lua
     * result.
     */
    fun publish(streamKey: String, originId: String) {
        val message = buildString(streamKey.length + originId.length + 1) {
            append(streamKey)
            append(MESSAGE_DELIMITER)
            append(originId)
        }

        topic.publish(message)
            .subscribe(
                {},
                { throwable ->
                    log.atFine()
                        .withCause(throwable)
                        .log("Failed to publish sync stream wakeup for '$streamKey'")
                },
            )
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
                wake(subscriber.sink)
            }
        }
    }
}