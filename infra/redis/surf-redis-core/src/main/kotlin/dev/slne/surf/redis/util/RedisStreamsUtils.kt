package dev.slne.surf.redis.util

import dev.slne.surf.redis.RedisInstance
import org.redisson.api.RStreamReactive
import org.redisson.api.stream.StreamMessageId
import org.redisson.api.stream.StreamRangeArgs
import org.redisson.api.stream.StreamReadArgs
import reactor.core.Disposable
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

fun <K : Any, V : Any> RStreamReactive<K, V>.fetchLatestStreamId(): Mono<StreamMessageId> {
    val args = StreamRangeArgs.startId(StreamMessageId.MAX)
        .endId(StreamMessageId.MIN)
        .count(1)

    return rangeReversed(args)
        .map { map -> map.keys.firstOrNull() ?: StreamMessageId(0, 0) }
        .defaultIfEmpty(StreamMessageId(0, 0))
        .onErrorReturn(StreamMessageId(0, 0))
}

fun <K : Any, V : Any> RStreamReactive<K, V>.pollContinuously(
    cursorId: AtomicReference<StreamMessageId>,
    wakeups: Flux<Unit>,
    pollInterval: Duration = 1.seconds,
    count: Int = 200,
    shouldPoll: () -> Boolean = { true },
    handler: Result<Map<StreamMessageId, Map<K, V>>>.() -> Unit,
): Disposable {
    val scheduler = RedisInstance.instance.streamPollScheduler
    val handlerScheduler = RedisInstance.instance.listenerScheduler

    val fallback = Flux.interval(
        pollInterval.toJavaDuration(),
        scheduler,
    ).map {}

    return Flux.merge(wakeups, fallback)
        .startWith(Unit)
        .onBackpressureLatest()
        .concatMap(
            {
                if (!shouldPoll()) {
                    Mono.empty()
                } else {
                    Mono.defer {
                        val args = StreamReadArgs.greaterThan(cursorId.get())
                            .count(count)

                        read(args)
                            .publishOn(handlerScheduler)
                            .doOnNext { batch ->
                                if (batch.isNotEmpty()) {
                                    handler(Result.success(batch))
                                }
                            }
                            .onErrorResume { throwable ->
                                handler(Result.failure(throwable))
                                Mono.empty()
                            }
                            .then()
                    }
                }
            },
            1,
        )
        .subscribe()
}
