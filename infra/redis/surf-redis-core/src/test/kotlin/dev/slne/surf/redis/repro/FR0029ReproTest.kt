package dev.slne.surf.redis.repro

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.util.LuaScriptExecutor
import dev.slne.surf.redis.util.LuaScriptRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.redisson.api.RScript
import org.redisson.api.RScriptReactive
import org.redisson.api.RedissonReactiveClient
import org.redisson.client.RedisTimeoutException
import org.redisson.client.codec.Codec
import reactor.core.Disposable
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import java.time.Duration
import kotlin.test.assertEquals

/**
 * Verifies that [LuaScriptExecutor] does not keep a failed `SCRIPT LOAD` (FR-0029).
 */
class FR0029ReproTest {

    private val script = mockk<RScriptReactive>()
    private val executor: LuaScriptExecutor

    init {
        val reactive = mockk<RedissonReactiveClient>()
        every { reactive.getScript(any<Codec>()) } returns script

        val api = mockk<RedisApi>()
        every { api.rawRedissonReactive } returns reactive

        val registry = mockk<LuaScriptRegistry>()
        every { registry.get("probe") } returns "return 1"

        every {
            script.evalSha<Long>(
                any<RScript.Mode>(),
                "sha-1",
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        } returns Mono.just(1L)

        executor = LuaScriptExecutor.getInstance(api, registry)
    }

    @Test
    fun `execute reloads the script after a transient SCRIPT LOAD failure`() {
        every { script.scriptLoad("return 1") } returnsMany listOf(
            Mono.error(RedisTimeoutException("transient SCRIPT LOAD timeout")),
            Mono.just("sha-1"),
        )

        val first = executeProbe()
        val second = executeProbe()
        val third = executeProbe()
        val secondFailure = second.exceptionOrNull()
        val thirdFailure = third.exceptionOrNull()

        assertEquals(
            expected = RedisTimeoutException::class,
            actual = first.exceptionOrNull()?.let { it::class },
            message = "the first execute() must see the transient SCRIPT LOAD failure",
        )
        assertEquals(
            expected = 1L,
            actual = second.getOrNull(),
            message = "second execute() after the transient failure got: $secondFailure",
        )
        assertEquals(
            expected = 1L,
            actual = third.getOrNull(),
            message = "a successful SCRIPT LOAD must stay cached, got: $thirdFailure",
        )
        verify(exactly = 2) { script.scriptLoad("return 1") }
    }

    @Test
    fun `execute reloads the script when the only caller cancelled a failing SCRIPT LOAD`() {
        val pendingLoad = Sinks.one<String>()
        every { script.scriptLoad("return 1") } returnsMany listOf(
            pendingLoad.asMono(),
            Mono.just("sha-1"),
        )

        val cancelledCall = executeProbeAsync()
        cancelledCall.dispose()
        pendingLoad.tryEmitError(RedisTimeoutException("transient SCRIPT LOAD timeout"))

        val next = executeProbe()
        val nextFailure = next.exceptionOrNull()

        assertEquals(
            expected = 1L,
            actual = next.getOrNull(),
            message = "execute() after the cancelled failing load got: $nextFailure",
        )
        verify(exactly = 2) { script.scriptLoad("return 1") }
    }

    private fun executeProbe(): Result<Long?> {
        return runCatching { probe().block(Duration.ofSeconds(5)) }
    }

    private fun executeProbeAsync(): Disposable {
        return probe().subscribe()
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
