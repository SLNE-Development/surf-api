package dev.slne.surf.redis.cache

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.*
import kotlinx.coroutines.*
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.redisson.api.stream.StreamMessageId
import org.redisson.client.codec.StringCodec
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/**
 * Verifies that a read or write of a cache that a write of another node overtakes leaves no
 * outdated entry in the near cache.
 *
 * Each test holds the reply to a command of node a at a proxy until node a has read the events of
 * the write of node b.
 */
class OvertakenNearCacheTest {
    private val callerScope = CoroutineScope(Dispatchers.Default)

    @AfterEach
    fun cancelCallers() {
        callerScope.cancel()
    }

    @Test
    fun `a SimpleRedisCache keeps no value that another node replaced during its read`() {
        withTwoNodes(createCache = { createSimpleCache(it) }) {
            runBlocking { writing.put(KEY, FIRST) }
            awaitDelivery()

            overtakeRead(
                answer = FIRST,
                read = { getCached(KEY) },
                overtaking = { put(KEY, SECOND) },
            )

            assertEquals(expected = SECOND, actual = runBlocking { reading.getCached(KEY) })
        }
    }

    @Test
    fun `a SimpleRedisCache keeps no value of a put that another node overtook`() {
        withTwoNodes(createCache = { createSimpleCache(it) }) {
            runBlocking {
                reading.put(KEY, SETUP)
                writing.put(OTHER_KEY, SETUP)
            }
            awaitDelivery()

            overtakeWrite(
                id = KEY,
                json = "\"$FIRST\"",
                write = { put(KEY, FIRST) },
                overtaking = { put(KEY, SECOND) },
            )

            assertEquals(expected = SECOND, actual = runBlocking { reading.getCached(KEY) })
        }
    }

    @Test
    fun `a SimpleSetRedisCache keeps no element that another node replaced during its read`() {
        withTwoNodes(createCache = { createSetCache(it) }) {
            runBlocking { writing.put("$KEY:$FIRST") }
            awaitDelivery()

            overtakeRead(
                answer = FIRST,
                read = { getCachedById(KEY) },
                overtaking = { put("$KEY:$SECOND") },
            )

            assertEquals(
                expected = "$KEY:$SECOND",
                actual = runBlocking { reading.getCachedById(KEY) },
            )
        }
    }

    @Test
    fun `a SimpleSetRedisCache keeps no element of a put that another node overtook`() {
        withTwoNodes(createCache = { createSetCache(it) }) {
            runBlocking {
                reading.put("$KEY:$SETUP")
                writing.put("$OTHER_KEY:$SETUP")
            }
            awaitDelivery()

            overtakeWrite(
                id = KEY,
                json = "\"$KEY:$FIRST\"",
                write = { put("$KEY:$FIRST") },
                overtaking = { put("$KEY:$SECOND") },
            )

            assertEquals(
                expected = "$KEY:$SECOND",
                actual = runBlocking { reading.getCachedById(KEY) },
            )
        }
    }

    @Test
    fun `a SimpleSetRedisCache keeps no index ids that another node extended during its read`() {
        withTwoNodes(createCache = { createSetCache(it) }) {
            runBlocking { writing.put("$KEY:$FIRST") }
            awaitDelivery()

            overtakeRead(
                answer = KEY,
                read = { findByIndexCached(Indexes.group, FIRST) },
                overtaking = { put("$OTHER_KEY:$FIRST") },
            )

            assertEquals(
                expected = setOf("$KEY:$FIRST", "$OTHER_KEY:$FIRST"),
                actual = runBlocking { reading.findByIndexCached(Indexes.group, FIRST) },
            )
        }
    }

    @Test
    fun `a SimpleSetRedisCache keeps no ids that another node extended during its read`() {
        withTwoNodes(createCache = { createSetCache(it) }) {
            runBlocking { writing.put("$KEY:$FIRST") }
            awaitDelivery()

            overtakeRead(
                answer = KEY,
                read = { findCached { true } },
                overtaking = { put("$OTHER_KEY:$SECOND") },
            )

            assertEquals(
                expected = setOf("$KEY:$FIRST", "$OTHER_KEY:$SECOND"),
                actual = runBlocking { reading.findCached { true } },
            )
        }
    }

    private fun <C : Any> withTwoNodes(
        createCache: RedisApi.(namespace: String) -> C,
        test: TwoNodes<C>.() -> Unit,
    ) {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val namespace = ReproRedis.uniqueId("overtaken")
                lateinit var reading: C
                lateinit var writing: C
                val readingApi = nodes.connect("node-a", proxy.redisUri) {
                    reading = createCache(namespace)
                }
                val writingApi = nodes.connect("node-b") { writing = createCache(namespace) }

                val twoNodes = TwoNodes(
                    proxy = proxy,
                    namespace = namespace,
                    readingApi = readingApi,
                    writingApi = writingApi,
                    reading = reading,
                    writing = writing,
                )
                twoNodes.test()
            }
        }
    }

    private fun RedisApi.createSimpleCache(namespace: String): SimpleRedisCache<String, String> {
        return createSimpleRedisCache(
            namespace = namespace,
            serializer = String.serializer(),
            ttl = 10.minutes,
            negativeTtl = 1.minutes,
        )
    }

    private fun RedisApi.createSetCache(namespace: String): SimpleSetRedisCache<String> {
        return createSimpleSetRedisCache(
            namespace = namespace,
            serializer = String.serializer(),
            ttl = 10.minutes,
            negativeTtl = 1.minutes,
            idOf = { element -> element.substringBefore(':') },
            indexes = Indexes,
        )
    }

    /**
     * The cache of one namespace on node a, which reaches Redis through [proxy], and on node b.
     */
    private inner class TwoNodes<C : Any>(
        private val proxy: ReproRedis.ReplyHoldingProxy,
        private val namespace: String,
        private val readingApi: RedisApi,
        private val writingApi: RedisApi,
        val reading: C,
        val writing: C,
    ) {
        /**
         * Waits until node a has processed every event of the stream.
         */
        fun awaitDelivery() {
            val streamKey = "$namespace:{$namespace}:__stream__"
            val stream = writingApi.redisson
                .getStream<String, String>(streamKey, StringCodec.INSTANCE)
            val lastId = stream.info.lastGeneratedId

            assertTrue(
                awaitCondition { reading.readCursorId() == lastId },
                "node a did not process the events up to $lastId",
            )
        }

        /**
         * Lets [overtaking] run on node b while the reply to [read], which contains [answer], is
         * on its way to node a.
         */
        fun overtakeRead(
            answer: String,
            read: suspend C.() -> Unit,
            overtaking: suspend C.() -> Unit,
        ) {
            overtake(
                reply = proxy.holdReplyContaining(answer),
                command = read,
                isExecuted = { true },
                overtaking = overtaking,
            )
        }

        /**
         * Lets [overtaking] run on node b after Redis committed [write], which stores [json] under
         * [id], and before node a gets the reply.
         */
        fun overtakeWrite(
            id: String,
            json: String,
            write: suspend C.() -> Unit,
            overtaking: suspend C.() -> Unit,
        ) {
            overtake(
                reply = proxy.holdReplyTo("EVALSHA"),
                command = write,
                isExecuted = { writingApi.rawGet("$namespace:{$namespace}:__val__:$id") == json },
                overtaking = overtaking,
            )
        }

        private fun overtake(
            reply: ReproRedis.ReplyHold,
            command: suspend C.() -> Unit,
            isExecuted: () -> Boolean,
            overtaking: suspend C.() -> Unit,
        ) {
            val pending = callerScope.async { reading.command() }
            assertReached(reply, "control: node a sends its command")
            assertTrue(awaitCondition(condition = isExecuted), "control: Redis ran the command")
            readingApi.occupyHeldConnection(ReproRedis.uniqueId("occupied"))

            runBlocking { writing.overtaking() }
            awaitDelivery()
            reply.release()

            runBlocking { pending.await() }
        }

        private fun Any.readCursorId(): StreamMessageId {
            val field = javaClass.getDeclaredField("cursorId")
            field.isAccessible = true

            return (field.get(this) as AtomicReference<*>).get() as StreamMessageId
        }
    }

    private object Indexes : RedisSetIndexes<String>() {
        val group by indexOne { element -> element.substringAfter(':') }
    }

    private companion object {
        const val KEY = "first-member"
        const val OTHER_KEY = "second-member"
        const val SETUP = "setup-value"
        const val FIRST = "stale-value"
        const val SECOND = "fresh-value"
    }
}
