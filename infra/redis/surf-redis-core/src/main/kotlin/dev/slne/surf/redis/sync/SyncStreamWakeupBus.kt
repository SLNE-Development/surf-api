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

    private val initialization: Mono<Void> by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        topic.addListener(String::class.java) { _, message ->
            handleWakeup(message)
        }
            .then()
            .cache()
    }

    fun init(): Mono<Void> = initialization

    /**
     * Registers a wakeup sink for [streamKey] on behalf of the structure with [originId].
     *
     * The sink is not woken by wakeups [publish]ed with the same [originId].
     */
    fun register(streamKey: String, originId: String): Sinks.Many<Unit> {
        val sink = Sinks.many()
            .multicast()
            .directBestEffort<Unit>()

        subscribers.computeIfAbsent(streamKey) {
            CopyOnWriteArrayList()
        }.add(Subscriber(originId, sink))

        return sink
    }

    fun unregister(
        streamKey: String,
        sink: Sinks.Many<Unit>,
    ) {
        val streamSubscribers = subscribers[streamKey] ?: return

        streamSubscribers.removeIf { subscriber -> subscriber.sink === sink }
        sink.tryEmitComplete()

        if (streamSubscribers.isEmpty()) {
            subscribers.remove(streamKey, streamSubscribers)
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
                subscriber.sink.tryEmitNext(Unit)
            }
        }
    }
}