package dev.slne.surf.redis.repro

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.util.LuaScriptExecutor
import dev.slne.surf.redis.util.LuaScriptRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.*
import org.junit.jupiter.api.Test
import org.redisson.api.RFuture
import org.redisson.api.RScript
import org.redisson.api.RedissonClient
import org.redisson.client.RedisTimeoutException
import org.redisson.client.codec.Codec
import org.redisson.misc.CompletableFutureWrapper
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that [LuaScriptExecutor] does not keep a failed `SCRIPT LOAD` (FR-0029).
 */
class FR0029ReproTest {

    private val script = mockk<RScript>()
    private val executor: LuaScriptExecutor

    init {
        val client = mockk<RedissonClient>()
        every { client.getScript(any<Codec>()) } returns script

        val api = mockk<RedisApi>()
        every { api.rawRedisson } returns client

        val registry = mockk<LuaScriptRegistry>()
        every { registry.get("probe") } returns "return 1"

        every {
            script.evalShaAsync<Long>(
                any<RScript.Mode>(),
                "sha-1",
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        } returns reply(1L)

        executor = LuaScriptExecutor.getInstance(api, registry)
    }

    @Test
    fun `execute reloads the script after a transient SCRIPT LOAD failure`() {
        val failure = CompletableFuture.failedFuture<String>(
            RedisTimeoutException("transient SCRIPT LOAD timeout"),
        )
        every { script.scriptLoadAsync("return 1") } returnsMany listOf(
            CompletableFutureWrapper(failure),
            reply("sha-1"),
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
        verify(exactly = 2) { script.scriptLoadAsync("return 1") }
    }

    @Test
    fun `execute reloads the script when the only caller cancelled a failing SCRIPT LOAD`() {
        val pendingLoad = CompletableFuture<String>()
        every { script.scriptLoadAsync("return 1") } returnsMany listOf(
            CompletableFutureWrapper(pendingLoad),
            reply("sha-1"),
        )

        runBlocking {
            val cancelledCall = launch(start = CoroutineStart.UNDISPATCHED) { probe() }
            cancelledCall.cancelAndJoin()
        }
        pendingLoad.completeExceptionally(RedisTimeoutException("transient SCRIPT LOAD timeout"))

        val next = executeProbe()
        val nextFailure = next.exceptionOrNull()

        assertEquals(
            expected = 1L,
            actual = next.getOrNull(),
            message = "execute() after the cancelled failing load got: $nextFailure",
        )
        verify(exactly = 2) { script.scriptLoadAsync("return 1") }
    }

    private fun executeProbe(): Result<Long> {
        return runCatching { runBlocking { withTimeout(5.seconds) { probe() } } }
    }

    private fun <T> reply(value: T): RFuture<T> {
        return CompletableFutureWrapper(value)
    }

    private suspend fun probe(): Long {
        return executor.execute(
            "probe",
            RScript.Mode.READ_WRITE,
            RScript.ReturnType.LONG,
            listOf("probe-key"),
        )
    }
}
