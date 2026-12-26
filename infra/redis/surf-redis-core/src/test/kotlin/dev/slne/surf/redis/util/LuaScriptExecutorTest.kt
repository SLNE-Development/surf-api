package dev.slne.surf.redis.util

import dev.slne.surf.redis.RedisApi
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.*
import org.junit.jupiter.api.Test
import org.redisson.api.RFuture
import org.redisson.api.RScript
import org.redisson.api.RedissonClient
import org.redisson.client.RedisNoScriptException
import org.redisson.client.codec.Codec
import org.redisson.misc.CompletableFutureWrapper
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies the shared `SCRIPT LOAD` of [LuaScriptExecutor]: whom a `NOSCRIPT` answer and a
 * cancelled caller affect, how often the script is sent again, and on which thread.
 */
class LuaScriptExecutorTest {

    private val script = mockk<RScript>()
    private val executor: LuaScriptExecutor

    init {
        val client = mockk<RedissonClient>()
        every { client.getScript(any<Codec>()) } returns script

        val api = mockk<RedisApi>()
        every { api.rawRedisson } returns client

        val registry = mockk<LuaScriptRegistry>()
        every { registry.get("probe") } returns "return 1"

        executor = LuaScriptExecutor.getInstance(api, registry)
    }

    @Test
    fun `a late NOSCRIPT keeps the SHA of a newer SCRIPT LOAD`() {
        val earlyAnswer = CompletableFuture<Long>()
        val lateAnswer = CompletableFuture<Long>()
        every { script.scriptLoadAsync("return 1") } returnsMany listOf(
            reply("flushed-sha"),
            reply("reloaded-sha"),
        )
        answerEvalSha("flushed-sha", earlyAnswer.asReply(), lateAnswer.asReply())
        answerEvalSha("reloaded-sha", reply(1L))

        runBlocking {
            val earlyCall = async(start = CoroutineStart.UNDISPATCHED) { probe() }
            val lateCall = async(start = CoroutineStart.UNDISPATCHED) { probe() }
            earlyAnswer.completeExceptionally(RedisNoScriptException("NOSCRIPT"))
            lateAnswer.completeExceptionally(RedisNoScriptException("NOSCRIPT"))

            assertEquals(expected = 1L, actual = withTimeout(TIMEOUT) { earlyCall.await() })
            assertEquals(expected = 1L, actual = withTimeout(TIMEOUT) { lateCall.await() })
        }

        verify(exactly = 2) { script.scriptLoadAsync("return 1") }
    }

    @Test
    fun `concurrent callers share one load, and a cancelled one sends nothing`() {
        val load = CompletableFuture<String>()
        every { script.scriptLoadAsync("return 1") } returns load.asReply()
        answerEvalSha("sha", reply(1L))

        runBlocking {
            val callers = List(CALLERS) { async(start = CoroutineStart.UNDISPATCHED) { probe() } }
            val cancelled = callers.filterIndexed { index, _ -> index % 2 == 0 }
            val remaining = callers - cancelled.toSet()
            for (caller in cancelled) {
                caller.cancel()
            }

            load.complete("sha")

            val replies = withTimeout(TIMEOUT) { remaining.awaitAll() }
            assertEquals(expected = List(CALLERS / 2) { 1L }, actual = replies)
        }

        verify(exactly = 1) { script.scriptLoadAsync("return 1") }
        verifyEvalSha(CALLERS / 2)
    }

    @Test
    fun `a script that stays unknown is sent again three times`() {
        every { script.scriptLoadAsync("return 1") } returns reply("sha")
        val unknown = CompletableFuture.failedFuture<Long>(RedisNoScriptException("NOSCRIPT"))
        answerEvalSha("sha", unknown.asReply())

        assertFailsWith<RedisNoScriptException> { runBlocking { probe() } }

        verify(exactly = 4) { script.scriptLoadAsync("return 1") }
        verifyEvalSha(4)
    }

    @Test
    fun `a loaded script is sent on the calling thread before the call suspends`() {
        every { script.scriptLoadAsync("return 1") } returns reply("sha")
        answerEvalSha("sha", reply(1L))
        runBlocking { probe() }

        var sender: Thread? = null
        every {
            script.evalShaAsync<Long>(
                any<RScript.Mode>(),
                "sha",
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        } answers {
            sender = Thread.currentThread()
            CompletableFuture<Long>().asReply()
        }

        runBlocking {
            val caller = launch(start = CoroutineStart.UNDISPATCHED) { probe() }

            assertSame(expected = Thread.currentThread(), actual = sender)
            caller.cancel()
        }
    }

    @Test
    fun `a cold load starts before the call returns inside an unconfined coroutine`() {
        every { script.scriptLoadAsync("return 1") } returns CompletableFuture<String>().asReply()

        runBlocking {
            launch(Dispatchers.Unconfined) {
                val subscription = monoOf { probe() }.subscribe()

                verify(exactly = 1) { script.scriptLoadAsync("return 1") }
                subscription.dispose()
            }
        }
    }

    @Test
    fun `a caller that is already cancelled loads no script`() {
        every { script.scriptLoadAsync("return 1") } returns reply("sha")

        runBlocking {
            launch {
                cancel()
                probe()
            }
        }

        verify(exactly = 0) { script.scriptLoadAsync("return 1") }
    }

    private fun answerEvalSha(sha: String, vararg answers: RFuture<Long>) {
        every {
            script.evalShaAsync<Long>(
                any<RScript.Mode>(),
                sha,
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        } returnsMany answers.toList()
    }

    private fun verifyEvalSha(count: Int) {
        verify(exactly = count) {
            script.evalShaAsync<Long>(
                any<RScript.Mode>(),
                any<String>(),
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        }
    }

    private fun <T> reply(value: T): RFuture<T> {
        return CompletableFuture.completedFuture(value).asReply()
    }

    private fun <T> CompletableFuture<T>.asReply(): RFuture<T> {
        return CompletableFutureWrapper(this)
    }

    private suspend fun probe(): Long {
        return executor.execute(
            "probe",
            RScript.Mode.READ_WRITE,
            RScript.ReturnType.LONG,
            listOf("probe-key"),
        )
    }

    private companion object {
        const val CALLERS = 100
        val TIMEOUT = 5.seconds
    }
}
