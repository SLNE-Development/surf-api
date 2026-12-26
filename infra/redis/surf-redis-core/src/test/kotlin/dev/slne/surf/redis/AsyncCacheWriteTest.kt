package dev.slne.surf.redis

import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleRedisCacheImpl
import dev.slne.surf.redis.cache.SimpleSetRedisCacheImpl
import dev.slne.surf.redis.repro.ReproRedis
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.redisson.api.*
import org.redisson.client.RedisException
import org.redisson.client.codec.Codec
import org.redisson.misc.CompletableFutureWrapper
import java.time.Duration
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.minutes

/**
 * Verifies that the caches write, run their scripts and refresh TTLs through the async client, and
 * that a TTL refresh that fails at the call does not reach the caller.
 *
 * The mocked [RedisApi] offers only the async client, so a command of the reactive one fails.
 */
class AsyncCacheWriteTest {

    private val client = mockk<RedissonClient>()
    private val api = mockk<RedisApi>()
    private val script = mockk<RScript>()
    private val set = mockk<RSet<String>>()
    private val bucket = mockk<RBucket<String>>()

    init {
        every { api.rawRedisson } returns client
        every { api.json } returns Json
        every { client.getScript(any<Codec>()) } returns script
        every { client.getSet<String>(any<String>(), any<Codec>()) } returns set
        every { client.getBucket<String>(any<String>(), any<Codec>()) } returns bucket
        every { script.scriptLoadAsync(any<String>()) } returns reply("sha")
        every {
            script.evalShaAsync<Any>(
                any<RScript.Mode>(),
                any<String>(),
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        } answers {
            val returnType = thirdArg<RScript.ReturnType>()

            reply(if (returnType == RScript.ReturnType.LIST) listOf(1L) else 1L)
        }
        every { set.readAllAsync() } returns reply(setOf("apple"))
        every { set.expireAsync(any<Duration>()) } returns reply(true)
        every { set.removeAsync(any<String>()) } returns reply(true)
        every { bucket.getAsync() } returns reply("\"apple\"")
        every { bucket.expireAsync(any<Duration>()) } returns reply(true)
    }

    @Test
    fun `every write of a SimpleRedisCache runs through the async client`() {
        val cache = simpleCache()

        runBlocking {
            cache.put("key", "apple")
            assertEquals(expected = "apple", actual = cache.getCached("key"))
            assertEquals(expected = 1L, actual = cache.invalidate("key"))
            assertEquals(expected = 1L, actual = cache.invalidateAll())
        }

        verifyScriptCalls(4)
    }

    @Test
    fun `every write of a SimpleSetRedisCache runs through the async client`() {
        val cache = setCache()

        runBlocking {
            cache.put("apple")
            cache.removeById("apple")
            cache.removeByIndex(Indexes.initial, "a")
            cache.invalidateAll()
        }

        verifyScriptCalls(4)
    }

    @Test
    fun `findCached removes a stale id and refreshes TTLs through the async client`() {
        every { bucket.getAsync() } returns reply(null)
        val cache = setCache()

        runBlocking {
            assertEquals(expected = emptySet(), actual = cache.findCached { true })
        }

        verify { set.removeAsync("apple") }
        verify { set.expireAsync(any<Duration>()) }
    }

    @Test
    fun `a TTL refresh that throws at the call does not reach the caller`() {
        val cache = setCache()

        runBlocking {
            cache.findByIndexCached(Indexes.initial, "a")
            every { set.expireAsync(any<Duration>()) } throws RedisException("expire")
            every {
                script.evalShaAsync<Any>(
                    any<RScript.Mode>(),
                    any<String>(),
                    any<RScript.ReturnType>(),
                    any<List<Any>>(),
                    *anyVararg<Any>(),
                )
            } throws RedisException("touch")

            assertEquals(
                expected = setOf("apple"),
                actual = cache.findByIndexCached(Indexes.initial, "a"),
            )
        }

        verify(exactly = 2) { set.expireAsync(any<Duration>()) }
    }

    private fun verifyScriptCalls(count: Int) {
        verify(exactly = count) {
            script.evalShaAsync<Any>(
                any<RScript.Mode>(),
                any<String>(),
                any<RScript.ReturnType>(),
                any<List<Any>>(),
                *anyVararg<Any>(),
            )
        }
    }

    private fun <T> reply(value: T): RFuture<T> {
        return CompletableFutureWrapper(CompletableFuture.completedFuture(value))
    }

    private fun simpleCache(): SimpleRedisCacheImpl<String, String> {
        return SimpleRedisCacheImpl(
            namespace = ReproRedis.uniqueId("async-write"),
            serializer = String.serializer(),
            ttl = TTL,
            negativeTtl = null,
            api = api,
        )
    }

    private fun setCache(): SimpleSetRedisCacheImpl<String> {
        return SimpleSetRedisCacheImpl(
            namespace = ReproRedis.uniqueId("async-set-write"),
            serializer = String.serializer(),
            idOf = { element -> element },
            indexes = Indexes,
            ttl = TTL,
            negativeTtl = null,
            api = api,
        )
    }

    private object Indexes : RedisSetIndexes<String>() {
        val initial by indexOne { element -> element.take(1) }
    }

    private companion object {
        val TTL = 10.minutes
    }
}
