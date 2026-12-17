package dev.slne.surf.redis.util

import reactor.core.Disposable
import reactor.core.publisher.Mono

/**
 * A cache or sync structure whose lifecycle the owning `RedisApi` drives.
 *
 * The owner calls [init] once when it connects and [dispose] when it disconnects. Consumers never
 * call either.
 */
@InternalRedisAPI
interface ManagedRedisComponent : Disposable {

    /**
     * Registers listeners and loads the remote state.
     */
    fun init(): Mono<Void>
}
