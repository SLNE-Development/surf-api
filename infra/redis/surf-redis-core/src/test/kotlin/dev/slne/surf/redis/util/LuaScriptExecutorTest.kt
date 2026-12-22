package dev.slne.surf.redis.util

import dev.slne.surf.redis.RedisApi
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.redisson.api.RScript
import org.redisson.api.RScriptReactive
import org.redisson.api.RedissonReactiveClient
import org.redisson.client.RedisNoScriptException
import org.redisson.client.codec.Codec
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

/**
 * Verifies that a `NOSCRIPT` answer only drops the SHA of the call it answers.
 */
class LuaScriptExecutorTest {

    private val script = mockk<RScriptReactive>()
    private val executor: LuaScriptExecutor

    init {
        val reactive = mockk<RedissonReactiveClient>()
        every { reactive.getScript(any<Codec>()) } returns script

        val api = mockk<RedisApi>()
        every { api.rawRedissonReactive } returns reactive

        val registry = mockk<LuaScriptRegistry>()
        every { registry.get("probe") } returns "return 1"

        executor = LuaScriptExecutor.getInstance(api, registry)
    }

    @Test
    fun `a late NOSCRIPT keeps the SHA of a newer SCRIPT LOAD`() {
        val earlyAnswer = Sinks.one<Long>()
        val lateAnswer = Sinks.one<Long>()
        every { script.scriptLoad("return 1") } returnsMany listOf(
            Mono.just("flushed-sha"),
            Mono.just("reloaded-sha"),
        )
        answerEvalSha("flushed-sha", earlyAnswer.asMono(), lateAnswer.asMono())
        answerEvalSha("reloaded-sha", Mono.just(1L))

        val earlyCall = probe().toFuture()
        val lateCall = probe().toFuture()
        earlyAnswer.tryEmitError(RedisNoScriptException("NOSCRIPT"))
        lateAnswer.tryEmitError(RedisNoScriptException("NOSCRIPT"))

        assertEquals(expected = 1L, actual = earlyCall.get(5, TimeUnit.SECONDS))
        assertEquals(expected = 1L, actual = lateCall.get(5, TimeUnit.SECONDS))
        verify(exactly = 2) { script.scriptLoad("return 1") }
    }

    private fun answerEvalSha(sha: String, vararg answers: Mono<Long>) {
        every {
            script.evalSha<Long>(
                any<RScript.Mode>(),
                sha,
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        } returnsMany answers.toList()
    }

    private fun probe(): Mono<Long> {
        return executor.execute(
            "probe",
            RScript.Mode.READ_WRITE,
            RScript.ReturnType.LONG,
            listOf("probe-key"),
        )
    }
}
