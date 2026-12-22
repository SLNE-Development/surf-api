package dev.slne.surf.redis.cache

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.*
import kotlinx.coroutines.*
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.redisson.client.RedisTimeoutException
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a cache write whose caller gets no answer leaves the near cache with the value that
 * Redis committed, or with none, and that a caller that is already cancelled writes nothing.
 *
 * The cache ignores the stream events of its own writes, so no poll repairs its near cache. The
 * tests hold the write or its reply at a proxy.
 */
class UnansweredCacheWriteTest {
    private val callerScope = CoroutineScope(Dispatchers.Default)

    @AfterEach
    fun cancelCallers() {
        callerScope.cancel()
    }

    @Test
    fun `a SimpleRedisCache reads the value of a cancelled put that Redis committed`() {
        withSimpleCache { proxy, api, cache, redisValue ->
            cancelAfterCommit(
                proxy = proxy,
                api = api,
                isCommitted = { redisValue() == "\"$SECOND\"" },
                write = { cache.put(KEY, SECOND) },
            )

            assertEquals(expected = SECOND, actual = runBlocking { cache.getCached(KEY) })
        }
    }

    @Test
    fun `a SimpleRedisCache reads no value after a cancelled invalidate that Redis committed`() {
        withSimpleCache { proxy, api, cache, redisValue ->
            cancelAfterCommit(
                proxy = proxy,
                api = api,
                isCommitted = { redisValue() == null },
                write = { cache.invalidate(KEY) },
            )

            assertNull(runBlocking { cache.getCached(KEY) })
        }
    }

    @Test
    fun `a SimpleRedisCache takes over a cancelled put that Redis commits after a read`() {
        withSimpleCache { proxy, api, cache, _ ->
            val request = proxy.holdRequestContaining(SECOND)
            val caller = callerScope.launch { cache.put(KEY, SECOND) }
            assertReached(request, "control: node a sends its put")
            runBlocking { caller.cancelAndJoin() }
            api.occupyHeldConnection(ReproRedis.uniqueId("occupied"))
            assertEquals(
                expected = FIRST,
                actual = runBlocking { cache.getCached(KEY) },
                message = "control: Redis has not committed the put yet",
            )

            request.release()

            assertTrue(
                awaitCondition { runBlocking { cache.getCached(KEY) } == SECOND },
                "the cache still reads ${runBlocking { cache.getCached(KEY) }} after Redis " +
                    "committed the cancelled put",
            )
        }
    }

    @Test
    fun `a SimpleRedisCache keeps a newer put when a cancelled put is answered late`() {
        withSimpleCache { proxy, api, cache, redisValue ->
            val reply = cancelAfterCommit(
                proxy = proxy,
                api = api,
                isCommitted = { redisValue() == "\"$SECOND\"" },
                write = { cache.put(KEY, SECOND) },
            )
            runBlocking { cache.put(KEY, THIRD) }

            reply.release()

            val hasReadAnotherValue = awaitCondition(
                timeout = 1.seconds,
                condition = { runBlocking { cache.getCached(KEY) } != THIRD },
            )
            assertFalse(
                hasReadAnotherValue,
                "the cache reads ${runBlocking { cache.getCached(KEY) }} instead of the newer put",
            )
        }
    }

    @Test
    fun `a SimpleRedisCache sends no put of a caller that is already cancelled`() {
        withSimpleCache { _, _, cache, redisValue ->
            runBlocking {
                launch {
                    cancel()
                    cache.put(KEY, SECOND)
                }
            }

            val hasChanged = awaitCondition(
                timeout = 1.seconds,
                condition = { redisValue() != "\"$FIRST\"" },
            )
            assertFalse(hasChanged, "Redis stores ${redisValue()} after a cancelled caller's put")
        }
    }

    @Test
    fun `a SimpleRedisCache reads the value of a timed out put that Redis committed`() {
        withSimpleCache(retryAttempts = 0) { proxy, api, cache, _ ->
            val reply = proxy.holdReplyTo("EVALSHA")
            val put = callerScope.async { runCatching { cache.put(KEY, SECOND) } }
            assertReached(reply, "control: node a sends its put")
            api.occupyHeldConnection(ReproRedis.uniqueId("occupied"))

            assertFailsWith<RedisTimeoutException> { runBlocking { put.await() }.getOrThrow() }
            reply.release()

            assertEquals(expected = SECOND, actual = runBlocking { cache.getCached(KEY) })
        }
    }

    @Test
    fun `a SimpleSetRedisCache reads the element of a cancelled put that Redis committed`() {
        withSetCache { proxy, api, cache, redisValue ->
            cancelAfterCommit(
                proxy = proxy,
                api = api,
                isCommitted = { redisValue() == "\"$SECOND_ELEMENT\"" },
                write = { cache.put(SECOND_ELEMENT) },
            )

            assertEquals(
                expected = SECOND_ELEMENT,
                actual = runBlocking { cache.getCachedById(KEY) },
            )
        }
    }

    @Test
    fun `a SimpleSetRedisCache reads no element after a cancelled removal that Redis committed`() {
        withSetCache { proxy, api, cache, redisValue ->
            cancelAfterCommit(
                proxy = proxy,
                api = api,
                isCommitted = { redisValue() == null },
                write = { cache.removeById(KEY) },
            )

            assertNull(runBlocking { cache.getCachedById(KEY) })
        }
    }

    /**
     * Cancels [write] after Redis committed it, while [proxy] still holds its reply.
     *
     * @return the hold of that reply
     */
    private fun cancelAfterCommit(
        proxy: ReproRedis.ReplyHoldingProxy,
        api: RedisApi,
        isCommitted: () -> Boolean,
        write: suspend () -> Unit,
    ): ReproRedis.ReplyHold {
        val reply = proxy.holdReplyTo("EVALSHA")
        val caller = callerScope.launch { write() }
        assertReached(reply, "control: node a sends its write")
        assertTrue(awaitCondition(condition = isCommitted), "control: Redis committed the write")

        runBlocking { caller.cancelAndJoin() }
        api.occupyHeldConnection(ReproRedis.uniqueId("occupied"))

        return reply
    }

    /**
     * Runs [test] with a cache of a node that reaches Redis through the proxy and holds [FIRST]
     * under [KEY], and with a reader of the value that Redis stores under that key.
     */
    private fun withSimpleCache(
        retryAttempts: Int? = null,
        test: (
            proxy: ReproRedis.ReplyHoldingProxy,
            api: RedisApi,
            cache: SimpleRedisCache<String, String>,
            redisValue: () -> String?,
        ) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val namespace = ReproRedis.uniqueId("unanswered-write")
                lateinit var cache: SimpleRedisCache<String, String>
                val api = nodes.connect("node-a", proxy.redisUri, retryAttempts) {
                    cache = createSimpleRedisCache(
                        namespace = namespace,
                        serializer = String.serializer(),
                        ttl = 10.minutes,
                        negativeTtl = 1.minutes,
                    )
                }
                val observer = nodes.connect("observer") {}
                runBlocking { cache.put(KEY, FIRST) }

                test(proxy, api, cache) { observer.rawGet(valueKey(namespace)) }
            }
        }
    }

    /**
     * The [SimpleSetRedisCache] counterpart of [withSimpleCache], which holds [FIRST_ELEMENT] with
     * the id [KEY].
     */
    private fun withSetCache(
        test: (
            proxy: ReproRedis.ReplyHoldingProxy,
            api: RedisApi,
            cache: SimpleSetRedisCache<String>,
            redisValue: () -> String?,
        ) -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val namespace = ReproRedis.uniqueId("unanswered-set-write")
                lateinit var cache: SimpleSetRedisCache<String>
                val api = nodes.connect("node-a", proxy.redisUri) {
                    cache = createSimpleSetRedisCache(
                        namespace = namespace,
                        serializer = String.serializer(),
                        ttl = 10.minutes,
                        negativeTtl = 1.minutes,
                        idOf = { element -> element.substringBefore(':') },
                    )
                }
                val observer = nodes.connect("observer") {}
                runBlocking { cache.put(FIRST_ELEMENT) }

                test(proxy, api, cache) { observer.rawGet(valueKey(namespace)) }
            }
        }
    }

    private fun valueKey(namespace: String): String = "$namespace:{$namespace}:__val__:$KEY"

    private companion object {
        const val KEY = "player"
        const val FIRST = "first-value"
        const val SECOND = "second-value"
        const val THIRD = "third-value"
        const val FIRST_ELEMENT = "$KEY:$FIRST"
        const val SECOND_ELEMENT = "$KEY:$SECOND"
    }
}
