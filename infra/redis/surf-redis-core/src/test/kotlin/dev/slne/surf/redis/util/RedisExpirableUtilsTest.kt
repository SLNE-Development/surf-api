package dev.slne.surf.redis.util

import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Job
import org.junit.jupiter.api.Test
import org.redisson.api.RExpirable
import org.redisson.misc.CompletableFutureWrapper
import java.time.Duration
import java.util.concurrent.CompletableFuture
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * Verifies that a round of the TTL refresh owns the commands it sends: a failed one and the end of
 * the refresh cancel the others, and no command follows one that throws at the call or has already
 * failed with an ordinary exception.
 */
class RedisExpirableUtilsTest {

    @Test
    fun `a failed command cancels the unanswered ones of its round`() {
        val unanswered = CompletableFuture<Boolean>()
        val failed = CompletableFuture.failedFuture<Boolean>(IllegalStateException("expire"))

        refreshing(expirable(unanswered), expirable(failed)) {
            assertTrue(
                awaitCondition { unanswered.isCancelled },
                "the round still waits for the unanswered command",
            )
        }
    }

    @Test
    fun `no command is sent after one of the round threw at the call`() {
        val failing = expirable(CompletableFuture())
        every { failing.expireAsync(any<Duration>()) } throws IllegalStateException("expire")
        val later = expirable(CompletableFuture())

        refreshing(expirable(CompletableFuture()), failing, later) {
            verify(exactly = 0) { later.expireAsync(any<Duration>()) }
        }
    }

    @Test
    fun `cancelling the refresh cancels every unanswered command`() {
        val first = CompletableFuture<Boolean>()
        val second = CompletableFuture<Boolean>()

        refreshing(expirable(first), expirable(second)) { refresh ->
            refresh.cancel()

            assertTrue(awaitCondition { first.isCancelled && second.isCancelled })
        }
    }

    private fun refreshing(vararg objects: RExpirable, test: (refresh: Job) -> Unit) {
        val refresh = RedisExpirableUtils.refreshContinuously(10.minutes, *objects)

        try {
            test(refresh)
        } finally {
            refresh.cancel()
        }
    }

    private fun expirable(reply: CompletableFuture<Boolean>): RExpirable {
        val expirable = mockk<RExpirable>()
        every { expirable.name } returns ReproRedis.uniqueId("expirable")
        every { expirable.expireAsync(any<Duration>()) } returns CompletableFutureWrapper(reply)

        return expirable
    }
}
