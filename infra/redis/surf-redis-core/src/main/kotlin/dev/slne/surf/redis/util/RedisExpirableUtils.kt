package dev.slne.surf.redis.util

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.redis.RedisInstance
import kotlinx.coroutines.*
import org.redisson.api.RExpirable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.toJavaDuration

object RedisExpirableUtils {
    private val log = logger()

    /**
     * Sets the TTL of [objects] to [ttl] now and then repeatedly until the returned job is
     * cancelled. A failed round is logged.
     *
     * @return the job of the refresh, already completed when [ttl] is zero or negative
     */
    fun refreshContinuously(ttl: Duration, vararg objects: RExpirable): Job {
        if (ttl == Duration.ZERO || ttl.isNegative()) return CompletableDeferred(Unit)

        val interval = Math.clamp(ttl.inWholeSeconds - 2, 1L, 15L).seconds
        val dispatcher = RedisInstance.instance.redissonExecutorService.asCoroutineDispatcher()

        return detachedScope.launch(dispatcher, start = CoroutineStart.UNDISPATCHED) {
            while (true) {
                refresh(objects, ttl)
                delay(interval)
            }
        }
    }

    private suspend fun refresh(objects: Array<out RExpirable>, ttl: Duration) {
        try {
            val javaTtl = ttl.toJavaDuration()

            coroutineScope {
                objects
                    .map { expirable ->
                        async(start = CoroutineStart.UNDISPATCHED) {
                            ensureActive()
                            expirable.expireAsync(javaTtl).awaitReply()
                        }
                    }
                    .awaitAll()
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val objectNames = objects.joinToString(", ") { it.name }

            log.atWarning()
                .withCause(e)
                .log("Failed to refresh TTL for Redis expirable objects: $objectNames")
        }
    }
}
