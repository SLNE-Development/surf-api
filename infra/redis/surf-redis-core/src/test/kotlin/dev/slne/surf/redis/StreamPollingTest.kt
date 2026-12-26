package dev.slne.surf.redis

import dev.slne.surf.redis.cache.RedisSetIndexes
import dev.slne.surf.redis.cache.SimpleRedisCache
import dev.slne.surf.redis.cache.SimpleSetRedisCache
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.repro.occupyHeldConnection
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.set.SyncSetChange
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.redisson.api.stream.StreamAddArgs
import org.redisson.client.codec.StringCodec
import org.redisson.misc.RedisURI
import org.testcontainers.containers.GenericContainer
import java.lang.ref.Reference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies when the sync structures and caches read their event streams: at once after a wakeup,
 * with the fallback when a wakeup is lost, and not at all once they are disposed.
 */
class StreamPollingTest {

    @Test
    fun `an idle structure and idle caches read their streams at the fallback only`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("idle")
                lateinit var node: Components
                nodes.connect("node-a", proxy.redisUri) { node = Components(this, id) }

                Thread.sleep(IDLE_WINDOW.inWholeMilliseconds)

                val reads = proxy.countReadsOf(node.streamKeys)
                assertTrue(
                    reads.all { count -> count in 1..MAX_IDLE_READS },
                    "reads of ${node.streamKeys} within $IDLE_WINDOW: $reads",
                )
                Reference.reachabilityFence(node)
            }
        }
    }

    @Test
    fun `a batch larger than the read limit arrives without waiting for the fallback`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("large-batch")
            val streamKey = "surf-redis:sync:set:$id:stream"
            lateinit var set: SyncSet<Int>
            val api = nodes.connect("node-a") { set = createSyncSet(id) }
            val batch = api.redisson.createBatch()
            val stream = batch.getStream<String, String>(streamKey, StringCodec.INSTANCE)

            for (version in 1..EVENTS) {
                val message = "$version\u0000node-x\u0000$version"
                stream.addAsync(StreamAddArgs.entries("T", "A", "M", message))
            }

            batch.execute()
            ReproRedis.wakeUp(set)

            assertTrue(
                awaitCondition(PROMPTLY) { set.size() == EVENTS },
                "node a holds ${set.size()} of $EVENTS elements after $PROMPTLY",
            )
        }
    }

    /**
     * The writes of node x publish no wakeup, as a lost wakeup and the cache writes of a node of an
     * earlier version do.
     */
    @Test
    fun `a write without a wakeup arrives with the next fallback`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("lost-wakeup")
            lateinit var node: Components
            val api = nodes.connect("node-a") { node = Components(this, id) }
            runBlocking {
                node.cache.put("key", "old")
                node.setCache.put("x:old")
            }

            api.appendForeignEvent(node.setStreamKey, type = "A", version = 1L, payload = "5")
            api.writeForeignCacheValue("$id-cache", id = "key", json = "\"new\"")
            api.writeForeignCacheValue("$id-set-cache", id = "x", json = "\"x:new\"")

            val hasArrived = awaitCondition(AFTER_FALLBACK) {
                5 in node.set &&
                    runBlocking { node.cache.getCached("key") } == "new" &&
                    runBlocking { node.setCache.getCachedById("x") } == "x:new"
            }

            assertTrue(hasArrived, "a write without a wakeup is missing after $AFTER_FALLBACK")
        }
    }

    @Test
    fun `every write of a SimpleRedisCache reaches another node at once`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("cache-wakeup")
            lateinit var reading: Components
            lateinit var writing: Components
            val api = nodes.connect("node-a") { reading = Components(this, id) }
            nodes.connect("node-b") { writing = Components(this, id) }
            val cache = reading.cache

            runBlocking { writing.cache.put("key", "1") }
            assertEquals(expected = "1", actual = runBlocking { cache.getCached("key") })

            runBlocking { writing.cache.put("key", "2") }
            assertFollows("put", "2") { cache.getCached("key") }

            runBlocking { writing.cache.invalidate("key") }
            assertFollows("invalidate", null) { cache.getCached("key") }

            runBlocking { cache.put("absent", "1") }
            api.redisson.getBucket<String>(valueKey("$id-cache", "absent")).delete()
            runBlocking { writing.cache.cachedOrLoadNullable("absent") { null } }
            assertFollows("put of a null", null) { cache.getCached("absent") }

            runBlocking { writing.cache.put("cleared", "1") }
            assertEquals(expected = "1", actual = runBlocking { cache.getCached("cleared") })
            runBlocking { writing.cache.invalidateAll() }
            assertFollows("invalidateAll", null) { cache.getCached("cleared") }
        }
    }

    @Test
    fun `every write of a SimpleSetRedisCache reaches another node at once`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("set-cache-wakeup")
            lateinit var reading: Components
            lateinit var writing: Components
            nodes.connect("node-a") { reading = Components(this, id) }
            nodes.connect("node-b") { writing = Components(this, id) }
            val cache = reading.setCache

            runBlocking { writing.setCache.put("x:1") }
            assertEquals(expected = "x:1", actual = runBlocking { cache.getCachedById("x") })

            runBlocking { writing.setCache.put("x:2") }
            assertFollows("put", "x:2") { cache.getCachedById("x") }

            runBlocking { writing.setCache.removeById("x") }
            assertFollows("removeById", null) { cache.getCachedById("x") }

            runBlocking { writing.setCache.put("y:3") }
            assertFollows("put of another element", "y:3") { cache.getCachedById("y") }
            runBlocking { writing.setCache.removeByIndex(Indexes.value, "3") }
            assertFollows("removeByIndex", null) { cache.getCachedById("y") }

            runBlocking { writing.setCache.put("z:4") }
            assertFollows("put before the clear", "z:4") { cache.getCachedById("z") }
            runBlocking { writing.setCache.invalidateAll() }
            assertFollows("invalidateAll", null) { cache.getCachedById("z") }
        }
    }

    @Test
    fun `a blocked and a failing listener of one structure delay no other structure`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("slow-listener")
            lateinit var slow: SyncSet<Int>
            lateinit var other: SyncSet<Int>
            lateinit var writtenSlow: SyncSet<Int>
            lateinit var writtenOther: SyncSet<Int>
            nodes.connect("node-a") {
                slow = createSyncSet("$id-slow")
                other = createSyncSet("$id-other")
            }
            nodes.connect("node-b") {
                writtenSlow = createSyncSet("$id-slow")
                writtenOther = createSyncSet("$id-other")
            }
            val heard = CopyOnWriteArrayList<Int>()
            val isBlocked = CountDownLatch(1)
            val release = CountDownLatch(1)
            slow.addListener { change ->
                if (change is SyncSetChange.Added) {
                    heard += change.element
                    isBlocked.countDown()
                    release.await(10, TimeUnit.SECONDS)
                    error("The listener failed.")
                }
            }

            try {
                runBlocking { writtenSlow.addAndAwait(1) }
                assertTrue(isBlocked.await(5, TimeUnit.SECONDS), "control: the listener runs")

                runBlocking { writtenOther.addAndAwait(2) }

                assertTrue(awaitCondition(PROMPTLY) { 2 in other }, "the other structure waited")
            } finally {
                release.countDown()
            }

            runBlocking { writtenSlow.addAndAwait(3) }
            assertTrue(
                awaitCondition(PROMPTLY) { heard == listOf(1, 3) },
                "the listener heard $heard after it threw",
            )
        }
    }

    @Test
    fun `a node resumes its wakeups and reads after it lost its connections`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("lost-connection")
                lateinit var set: SyncSet<Int>
                lateinit var otherSet: SyncSet<Int>
                nodes.connect("node-a", proxy.redisUri) { set = createSyncSet(id) }
                nodes.connect("node-b") { otherSet = createSyncSet(id) }
                runBlocking { otherSet.addAndAwait(1) }
                assertTrue(awaitCondition { 1 in set }, "control: node a reads the set")
                val subscriptions = proxy.countRequestsContaining(WAKEUP_SUBSCRIPTION)

                proxy.dropConnections()
                runBlocking { otherSet.addAndAwait(2) }

                assertTrue(
                    awaitCondition(AFTER_FALLBACK) { 2 in set },
                    "node a holds ${set.snapshot()} but Redis holds [1, 2]",
                )
                assertTrue(
                    awaitCondition(PROMPTLY) {
                        proxy.countRequestsContaining(WAKEUP_SUBSCRIPTION) > subscriptions
                    },
                    "node a did not subscribe to the wakeups again",
                )
                Thread.sleep(SUBSCRIPTION_WINDOW.inWholeMilliseconds)

                runBlocking { otherSet.addAndAwait(3) }

                assertTrue(awaitCondition(PROMPTLY) { 3 in set }, "no wakeup after the reconnect")
            }
        }
    }

    @Test
    fun `a node resumes its wakeups and reads after Redis restarted without its data`() {
        restartingRedis().use { redis ->
            redis.start()
            val uri = RedisURI("redis://${redis.host}:${redis.getMappedPort(REDIS_PORT)}")

            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("restart")
                lateinit var set: SyncSet<Int>
                lateinit var otherSet: SyncSet<Int>
                nodes.connect("node-a", uri) { set = createSyncSet(id) }
                nodes.connect("node-b", uri) { otherSet = createSyncSet(id) }
                runBlocking { otherSet.addAndAwait(1) }
                assertTrue(awaitCondition { 1 in set }, "control: node a reads the set")

                redis.execInContainer("redis-cli", "shutdown", "nosave")
                assertTrue(
                    awaitCondition(AFTER_FALLBACK) {
                        redis.execInContainer("redis-cli", "ping").stdout.trim() == "PONG"
                    },
                    "control: Redis restarted",
                )
                runBlocking { otherSet.addAndAwait(2) }

                assertTrue(
                    awaitCondition(AFTER_FALLBACK) { set.snapshot() == setOf(2) },
                    "node a holds ${set.snapshot()} but Redis holds [2]",
                )

                assertTrue(
                    awaitCondition(AFTER_FALLBACK) { redis.countWakeupSubscribers() == 1 },
                    "the nodes did not subscribe to the wakeups again",
                )
                Thread.sleep(SUBSCRIPTION_WINDOW.inWholeMilliseconds)

                runBlocking { otherSet.addAndAwait(3) }

                assertTrue(awaitCondition(PROMPTLY) { 3 in set }, "no wakeup after the restart")
            }
        }
    }

    /**
     * A second API keeps the client of node a open, so that a loop which outlived the disconnect
     * could still read.
     */
    @Test
    fun `a disconnect during a read leaves no loop behind`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("disposed-read")
                lateinit var node: Components
                lateinit var writing: Components
                val api = nodes.connect("node-a", proxy.redisUri) { node = Components(this, id) }
                nodes.connect("node-a-neighbour", proxy.redisUri) {}
                nodes.connect("node-b") { writing = Components(this, id) }
                val heard = CopyOnWriteArrayList<SyncSetChange<Int>>()
                node.set.addListener { change -> heard += change }

                val setRead = proxy.holdReplyContaining(HELD_ELEMENT.toString())
                runBlocking { writing.set.addAndAwait(HELD_ELEMENT) }
                assertTrue(setRead.reached.await(5, TimeUnit.SECONDS), "control: the set reads")
                api.occupyHeldConnection("$id:blocking")
                val cacheRead = proxy.holdReplyContaining(HELD_ID)
                runBlocking { writing.cache.put(HELD_ID, "value") }
                assertTrue(cacheRead.reached.await(5, TimeUnit.SECONDS), "control: the cache reads")

                (api as OwnedRedisApi).disconnect()
                setRead.release()
                cacheRead.release()
                val reads = proxy.countReadsOf(node.streamKeys)

                Thread.sleep(AFTER_FALLBACK.inWholeMilliseconds)

                assertEquals(
                    expected = reads,
                    actual = proxy.countReadsOf(node.streamKeys),
                    message = "reads of the disconnected node",
                )
                assertEquals(
                    expected = emptyList(),
                    actual = heard,
                    message = "changes of the disposed set",
                )
            }
        }
    }

    /**
     * Returns a Redis whose server starts again, without its data, two seconds after it stopped.
     */
    private fun restartingRedis(): GenericContainer<*> {
        val server = "while true; do redis-server --save '' --protected-mode no; sleep 2; done"

        return GenericContainer("redis:7.4-alpine")
            .withCommand("sh", "-c", server)
            .withExposedPorts(REDIS_PORT)
    }

    /**
     * Returns how many connections Redis counts on the wakeup channel.
     */
    private fun GenericContainer<*>.countWakeupSubscribers(): Int {
        val reply = execInContainer("redis-cli", "pubsub", "numsub", "surf-redis:sync:wakeup")

        return reply.stdout.trim().lines().last().toInt()
    }

    private fun ReproRedis.ReplyHoldingProxy.countReadsOf(streamKeys: List<String>): List<Int> {
        return streamKeys.map { streamKey ->
            countRequestsContaining(ReproRedis.streamReadOf(streamKey))
        }
    }

    private fun <T> assertFollows(write: String, expected: T, actual: suspend () -> T) {
        val hasFollowed = awaitCondition(PROMPTLY) { runBlocking { actual() } == expected }

        assertTrue(hasFollowed, "the near cache did not follow the $write within $PROMPTLY")
    }

    private fun valueKey(namespace: String, id: String): String {
        return "$namespace:{$namespace}:__val__:$id"
    }

    /**
     * Appends an event of a node that does not exist to [streamKey] without publishing its wakeup.
     */
    private fun RedisApi.appendForeignEvent(
        streamKey: String,
        type: String,
        version: Long,
        payload: String,
    ) {
        val message = "$version\u0000node-x\u0000$payload"
        redisson.getStream<String, String>(streamKey, StringCodec.INSTANCE)
            .add(StreamAddArgs.entries("T", type, "M", message))
    }

    /**
     * Stores [json] under [id] of a cache as a node that publishes no wakeup does.
     */
    private fun RedisApi.writeForeignCacheValue(namespace: String, id: String, json: String) {
        val prefix = "$namespace:{$namespace}"
        redisson.getBucket<String>(valueKey(namespace, id), StringCodec.INSTANCE).set(json)
        val version = redisson.getAtomicLong("$prefix:__version__").incrementAndGet()

        appendForeignEvent("$prefix:__stream__", type = "V", version = version, payload = id)
    }

    /**
     * A sync set and both caches of one node, all named after [id].
     */
    private class Components(api: RedisApi, id: String) {
        val setStreamKey = "surf-redis:sync:set:$id:stream"
        val streamKeys = listOf(
            setStreamKey,
            "$id-cache:{$id-cache}:__stream__",
            "$id-set-cache:{$id-set-cache}:__stream__",
        )
        val set: SyncSet<Int> = api.createSyncSet(id)
        val cache: SimpleRedisCache<String, String> = api.createSimpleRedisCache(
            namespace = "$id-cache",
            ttl = TTL,
            negativeTtl = TTL,
        )
        val setCache: SimpleSetRedisCache<String> = api.createSimpleSetRedisCache(
            namespace = "$id-set-cache",
            ttl = TTL,
            negativeTtl = null,
            idOf = { element -> element.substringBefore(':') },
            indexes = Indexes,
        )
    }

    private object Indexes : RedisSetIndexes<String>() {
        val value by indexOne { element -> element.substringAfter(':') }
    }

    private companion object {
        const val REDIS_PORT = 6379
        const val EVENTS = 2_000
        const val HELD_ELEMENT = 987_654_321
        const val HELD_ID = "held-cache-entry"
        const val WAKEUP_SUBSCRIPTION = "\r\nSUBSCRIBE\r\n\$22\r\nsurf-redis:sync:wakeup\r\n"

        /**
         * The read at the start and the first fallback read, which may fall into [IDLE_WINDOW].
         */
        const val MAX_IDLE_READS = 2

        val TTL = 10.minutes
        val IDLE_WINDOW = 5.seconds
        val PROMPTLY = 5.seconds
        val SUBSCRIPTION_WINDOW = 0.5.seconds

        /**
         * Longer than the 15 seconds after which a poll loop reads without a wakeup.
         */
        val AFTER_FALLBACK = 17.seconds
    }
}
