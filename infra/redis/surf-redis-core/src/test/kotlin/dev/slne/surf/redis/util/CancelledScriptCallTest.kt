package dev.slne.surf.redis.util

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.cache.SimpleRedisCache
import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.set.SyncSet
import kotlinx.coroutines.*
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies what becomes of a write whose caller is cancelled while its script is loaded, or while
 * it is loaded and sent again after a `NOSCRIPT`.
 *
 * The write runs to its end without the caller. The tests hold the reply to the `SCRIPT LOAD` or
 * to the script at a proxy and cancel the caller meanwhile. `CancelledWriteConvergenceTest` and
 * `UnansweredCacheWriteTest` cover the cancellation while a loaded script is unanswered.
 */
class CancelledScriptCallTest {
    private val callerScope = CoroutineScope(Dispatchers.Default)

    @AfterEach
    fun cancelCallers() {
        callerScope.cancel()
    }

    @Test
    fun `an addAndAwait cancelled during its script load is still committed`() {
        withSet {
            val load = proxy.holdReplyTo(SCRIPT_LOAD)
            val add = startCaller { set.addAndAwait(FIRST) }
            assertReached(load, "control: node a loads its add script")

            runBlocking { add.cancelAndJoin() }
            load.release()

            assertCommitted(FIRST)
        }
    }

    @Test
    fun `an addRemote cancelled during its script load reaches the local view`() {
        withSet {
            val load = proxy.holdReplyTo(SCRIPT_LOAD)
            val add = startCaller { set.addRemote(FIRST) }
            assertReached(load, "control: node a loads its add script")

            add.cancel()
            load.release()
            runBlocking { withTimeout(TIMEOUT) { add.join() } }

            assertTrue(FIRST in set, "node a holds ${set.snapshot()} after its addRemote ended")
            assertCommitted(FIRST)
        }
    }

    @Test
    fun `cancelling one caller keeps the shared script load for the other callers`() {
        withSet {
            val loadsBefore = proxy.countRequestsContaining(SCRIPT_LOAD)
            val load = proxy.holdReplyTo(SCRIPT_LOAD)
            val cancelled = startCaller { set.addAndAwait(FIRST) }
            val other = callerScope.async(start = CoroutineStart.UNDISPATCHED) {
                set.addAndAwait(SECOND)
            }
            assertReached(load, "control: node a loads its add script")

            runBlocking { cancelled.cancelAndJoin() }
            load.release()

            assertTrue(runBlocking { withTimeout(TIMEOUT) { other.await() } })
            assertCommitted(FIRST)
            assertCommitted(SECOND)
            assertEquals(
                expected = loadsBefore + 1,
                actual = proxy.countRequestsContaining(SCRIPT_LOAD),
                message = "script loads of both callers",
            )
        }
    }

    @Test
    fun `an addAndAwait cancelled during the reload after a NOSCRIPT is still committed`() {
        withSet {
            flushLoadedAddScript()
            val reload = proxy.holdReplyTo(SCRIPT_LOAD)
            val add = startCaller { set.addAndAwait(FIRST) }
            assertReached(reload, "control: node a loads its add script again")

            runBlocking { add.cancelAndJoin() }
            reload.release()

            assertCommitted(FIRST)
        }
    }

    @Test
    fun `an addAndAwait cancelled while the script sent again is unanswered is committed`() {
        withSet {
            flushLoadedAddScript()
            val reload = proxy.holdReplyTo(SCRIPT_LOAD)
            val add = startCaller { set.addAndAwait(FIRST) }
            assertReached(reload, "control: node a loads its add script again")
            val resent = proxy.holdReplyTo("EVALSHA")
            reload.release()
            assertReached(resent, "control: node a sends its add again")

            runBlocking { add.cancelAndJoin() }
            resent.release()

            assertCommitted(FIRST)
        }
    }

    @Test
    fun `a cache put cancelled during its script load is still committed`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val namespace = ReproRedis.uniqueId("cancelled-load")
                lateinit var cache: SimpleRedisCache<String, String>
                nodes.connect("node-a", proxy.redisUri) {
                    cache = createSimpleRedisCache(
                        namespace = namespace,
                        serializer = String.serializer(),
                        ttl = 10.minutes,
                        negativeTtl = null,
                    )
                }
                val observer = nodes.connect("observer") {}
                val load = proxy.holdReplyTo(SCRIPT_LOAD)
                val put = startCaller { cache.put(KEY, VALUE) }
                assertReached(load, "control: node a loads its put script")

                runBlocking { put.cancelAndJoin() }
                load.release()

                val valueKey = "$namespace:{$namespace}:__val__:$KEY"
                assertTrue(
                    awaitCondition { observer.rawGet(valueKey) == "\"$VALUE\"" },
                    "Redis holds ${observer.rawGet(valueKey)} after the cancelled put",
                )
                assertEquals(expected = VALUE, actual = runBlocking { cache.getCached(KEY) })
            }
        }
    }

    /**
     * Launches [call] and returns once it has suspended, so that its write has been started.
     */
    private fun startCaller(call: suspend () -> Unit): Job {
        return callerScope.launch(start = CoroutineStart.UNDISPATCHED) { call() }
    }

    private fun withSet(test: SetNode.() -> Unit) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("cancelled-load")
                lateinit var set: SyncSet<Int>
                nodes.connect("node-a", proxy.redisUri) { set = createSyncSet(id) }
                val observer = nodes.connect("observer") {}

                SetNode(proxy, observer, set, "surf-redis:sync:set:$id:snapshot").test()
            }
        }
    }

    /**
     * A [set] of node a, which reaches Redis through [proxy], and an [observer] that reads and
     * changes Redis directly.
     */
    private class SetNode(
        val proxy: ReproRedis.ReplyHoldingProxy,
        val observer: RedisApi,
        val set: SyncSet<Int>,
        private val dataKey: String,
    ) {

        /**
         * Lets node a load its add script and then removes every script from Redis, so that the
         * next add is answered with `NOSCRIPT`.
         */
        fun flushLoadedAddScript() {
            runBlocking { set.addAndAwait(WARM_UP) }
            observer.redisson.script.scriptFlush()
        }

        fun assertCommitted(element: Int) {
            assertTrue(
                awaitCondition { element.toString() in observer.rawSet(dataKey) },
                "Redis holds ${observer.rawSet(dataKey)} without $element",
            )
            assertTrue(element in set, "node a holds ${set.snapshot()} without $element")
        }
    }

    private companion object {
        const val SCRIPT_LOAD = "\r\nLOAD\r\n"
        const val WARM_UP = 1
        const val FIRST = 2
        const val SECOND = 3
        const val KEY = "player"
        const val VALUE = "value"
        val TIMEOUT = 5.seconds
    }
}
