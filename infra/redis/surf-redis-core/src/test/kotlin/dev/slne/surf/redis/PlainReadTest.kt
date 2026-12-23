package dev.slne.surf.redis

import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleRedisCacheImpl
import dev.slne.surf.redis.cache.SimpleSetRedisCacheImpl
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.sync.JsonSyncValueCodec
import dev.slne.surf.redis.sync.list.SyncListImpl
import dev.slne.surf.redis.sync.map.SyncMapImpl
import dev.slne.surf.redis.sync.set.SyncSetImpl
import dev.slne.surf.redis.sync.value.SyncValueImpl
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.redisson.api.*
import org.redisson.client.codec.Codec
import org.redisson.misc.CompletableFutureWrapper
import java.time.Duration
import java.util.concurrent.CompletableFuture
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes

/**
 * Verifies the plain reads of the caches and of the `*Remote` methods: what they return, that they
 * go through the async client, and how they treat a missing reply and a cancelled caller.
 *
 * The mocked [RedisApi] offers only the async client, so a read through the reactive one fails.
 */
class PlainReadTest {

    private val client = mockk<RedissonClient>()
    private val api = mockk<RedisApi>()
    private val list = mockk<RList<String>>()
    private val set = mockk<RSet<String>>()
    private val map = mockk<RMap<String, String>>()
    private val bucket = mockk<RBucket<String>>()

    init {
        every { api.rawRedisson } returns client
        every { api.json } returns Json
        every { client.getList<String>(any<String>(), any<Codec>()) } returns list
        every { client.getSet<String>(any<String>(), any<Codec>()) } returns set
        every { client.getMap<String, String>(any<String>(), any<Codec>()) } returns map
        every { client.getBucket<String>(any<String>(), any<Codec>()) } returns bucket
    }

    @Test
    fun `every plain read returns what Redis holds`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("plain-read")
            lateinit var writer: Structures
            lateinit var reader: Structures
            nodes.connect("plain-read-writer") { writer = Structures(this, id) }
            nodes.connect("plain-read-reader") { reader = Structures(this, id) }

            runBlocking {
                writer.list.addRemote("apple")
                writer.set.addRemote("apple")
                writer.map.putRemote("key", "apple")
                writer.value.getAndSetRemote("apple")
                writer.cache.put("key", "apple")
                writer.setCache.put("apple")

                assertEquals(expected = "apple", actual = reader.list.getRemote(0))
                assertNull(reader.list.getRemote(1))
                assertTrue(reader.list.containsRemote("apple"))
                assertFalse(reader.list.containsRemote("pear"))
                assertEquals(expected = 1, actual = reader.list.sizeRemote())

                assertTrue(reader.set.containsRemote("apple"))
                assertFalse(reader.set.containsRemote("pear"))
                assertEquals(expected = 1, actual = reader.set.sizeRemote())

                assertEquals(expected = "apple", actual = reader.map.getRemote("key"))
                assertNull(reader.map.getRemote("other"))
                assertTrue(reader.map.containsKeyRemote("key"))
                assertFalse(reader.map.containsKeyRemote("other"))
                assertEquals(expected = 1, actual = reader.map.sizeRemote())
                assertEquals(
                    expected = "apples",
                    actual = reader.map.computeRemote("key") { _, current -> "${current}s" },
                )

                assertEquals(
                    expected = "apples",
                    actual = reader.value.updateAndGetRemote { current -> "${current}s" },
                )

                assertEquals(expected = "apple", actual = reader.cache.getCached("key"))
                assertNull(reader.cache.getCached("other"))

                assertEquals(
                    expected = setOf("apple"),
                    actual = reader.setCache.findByIndexCached(Indexes.initial, "a"),
                )
                assertEquals(
                    expected = setOf("apple"),
                    actual = reader.setCache.findCached { true },
                )
                assertNull(reader.setCache.getCachedById("pear"))
            }
        }
    }

    @Test
    fun `a missing reply reads as an absent element`() {
        every { list.getAsync(0) } returns missingReply()
        every { map.getAsync(any<String>()) } returns missingReply()
        every { bucket.getAsync() } returns missingReply()
        every { set.readAllAsync() } returns missingReply()
        every { set.expireAsync(any<Duration>()) } returns missingReply()

        runBlocking {
            assertNull(syncList().getRemote(0))
            assertNull(syncMap().getRemote("key"))
            assertNull(syncMap().computeRemote("key") { _, current -> current })
            assertNull(simpleCache().getCached("key"))
            assertNull(setCache().getCachedById("apple"))
            assertEquals(
                expected = emptySet(),
                actual = setCache().findByIndexCached(Indexes.initial, "a"),
            )
            assertEquals(expected = emptySet(), actual = setCache().findCached { true })
        }
    }

    @Test
    fun `a read without the reply it always has fails`() {
        every { list.containsAsync(any<String>()) } returns missingReply()
        every { list.sizeAsync() } returns missingReply()
        every { set.containsAsync(any<String>()) } returns missingReply()
        every { set.sizeAsync() } returns missingReply()
        every { map.containsKeyAsync(any<String>()) } returns missingReply()
        every { map.sizeAsync() } returns missingReply()

        runBlocking {
            assertFailsWith<NoSuchElementException> { syncList().containsRemote("apple") }
            assertFailsWith<NoSuchElementException> { syncList().sizeRemote() }
            assertFailsWith<NoSuchElementException> { syncSet().containsRemote("apple") }
            assertFailsWith<NoSuchElementException> { syncSet().sizeRemote() }
            assertFailsWith<NoSuchElementException> { syncMap().containsKeyRemote("key") }
            assertFailsWith<NoSuchElementException> { syncMap().sizeRemote() }
        }
    }

    @Test
    fun `a cancelled caller does not transform a reply that has already arrived`() {
        val transformed = ArrayList<String>()

        runBlocking {
            lateinit var caller: Job
            every { map.getAsync(any<String>()) } answers {
                caller.cancel()
                missingReply()
            }
            every { bucket.getAsync() } answers {
                caller.cancel()
                missingReply()
            }

            caller = launch(start = CoroutineStart.LAZY) {
                syncMap().computeRemote("key") { _, current ->
                    transformed += "map"
                    current
                }
            }
            caller.join()

            caller = launch(start = CoroutineStart.LAZY) {
                syncValue().updateAndGetRemote { current ->
                    transformed += "value"
                    current
                }
            }
            caller.join()
        }

        verify { map.getAsync(any<String>()) }
        verify { bucket.getAsync() }
        assertEquals(expected = emptyList(), actual = transformed)
    }

    private fun <T> missingReply(): RFuture<T> {
        return CompletableFutureWrapper(CompletableFuture.completedFuture(null))
    }

    private fun codec(): JsonSyncValueCodec<String> = JsonSyncValueCodec(api, String.serializer())

    private fun syncList(): SyncListImpl<String> {
        return SyncListImpl(api, ReproRedis.uniqueId("list"), TTL, codec())
    }

    private fun syncSet(): SyncSetImpl<String> {
        return SyncSetImpl(api, ReproRedis.uniqueId("set"), TTL, codec())
    }

    private fun syncMap(): SyncMapImpl<String, String> {
        return SyncMapImpl(
            api,
            ReproRedis.uniqueId("map"),
            TTL,
            keyCodec = codec(),
            valueCodec = codec(),
        )
    }

    private fun syncValue(): SyncValueImpl<String> {
        return SyncValueImpl(
            api,
            ReproRedis.uniqueId("value"),
            codec(),
            defaultValue = "default",
            TTL,
        )
    }

    private fun simpleCache(): SimpleRedisCacheImpl<String, String> {
        return SimpleRedisCacheImpl(
            namespace = ReproRedis.uniqueId("cache"),
            serializer = String.serializer(),
            ttl = TTL,
            negativeTtl = NEGATIVE_TTL,
            api = api,
        )
    }

    private fun setCache(): SimpleSetRedisCacheImpl<String> {
        return SimpleSetRedisCacheImpl(
            namespace = ReproRedis.uniqueId("set-cache"),
            serializer = String.serializer(),
            idOf = { element -> element },
            indexes = Indexes,
            ttl = TTL,
            negativeTtl = NEGATIVE_TTL,
            api = api,
        )
    }

    private class Structures(api: RedisApi, id: String) {
        val list = api.createSyncList<String>(id)
        val set = api.createSyncSet<String>(id)
        val map = api.createSyncMap<String, String>(id)
        val value = api.createSyncValue(id, defaultValue = "default")
        val cache = api.createSimpleRedisCache<String, String>(
            namespace = "$id-cache",
            serializer = String.serializer(),
            ttl = TTL,
            negativeTtl = NEGATIVE_TTL,
        )
        val setCache = api.createSimpleSetRedisCache(
            namespace = "$id-set-cache",
            serializer = String.serializer(),
            ttl = TTL,
            negativeTtl = NEGATIVE_TTL,
            idOf = { element -> element },
            indexes = Indexes,
        )
    }

    private object Indexes : RedisSetIndexes<String>() {
        val initial by indexOne { element -> element.take(1) }
    }

    private companion object {
        val TTL = 10.minutes
        val NEGATIVE_TTL = 1.minutes
    }
}
