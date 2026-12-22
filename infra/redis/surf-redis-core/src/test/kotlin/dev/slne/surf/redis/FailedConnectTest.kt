package dev.slne.surf.redis

import dev.slne.surf.redis.cache.SimpleRedisCache
import dev.slne.surf.redis.codec.RedisCodec
import dev.slne.surf.redis.codec.writeString
import dev.slne.surf.redis.internal.RedissonConnectionKey
import dev.slne.surf.redis.internal.SharedRedissonClientRegistry
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.sync.set.SyncSet
import io.netty.buffer.ByteBuf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.redisson.client.codec.StringCodec
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies a connect in which one component fails: it reports the failure, and the other
 * components leave no listener, no request and no lease behind.
 *
 * The failing component is a set whose codec cannot decode the element that node w stored.
 */
class FailedConnectTest {

    @Test
    fun `a failed connect leaves nothing of the other components behind`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val failingId = storeElement(nodes)
                val peer = nodes.connect("node-b", proxy.redisUri) {}
                val healthyId = ReproRedis.uniqueId("healthy")
                val namespace = "$healthyId-cache"
                val pollsOfBoth = listOf(
                    pollArguments("surf-redis:sync:set:$healthyId:stream"),
                    pollArguments("$namespace:{$namespace}:__stream__"),
                )
                var haveBothPolled = false
                val codec = DecodeFailingCodec {
                    haveBothPolled = awaitCondition {
                        pollsOfBoth.all { poll -> proxy.countRequestsContaining(poll) > 0 }
                    }
                    throw AssertionError("The codec is broken.")
                }
                lateinit var failed: OwnedRedisApi

                val failure = assertFails {
                    nodes.connect("node-a", proxy.redisUri) {
                        failed = this as OwnedRedisApi
                        createSyncSet<Int>(healthyId, ttl = SHORT_TTL)
                        createHealthyCache(namespace)
                        createSyncSet(failingId, codec)
                    }
                }

                assertTrue(failure.isCausedBy<AssertionError>(), "the connect failed with $failure")
                assertTrue(haveBothPolled, "control: the other set and the cache were started")
                assertFalse(failed.isConnected())
                assertFailsWith<IllegalStateException> { failed.connect() }
                assertEquals(
                    expected = 1,
                    actual = ownersOfClient(proxy).size,
                    message = "leases of the client: ${ownersOfClient(proxy)}",
                )
                assertNoListeners(peer)
                assertNoFurtherRequest(proxy, healthyId)
            }
        }
    }

    @Test
    @Timeout(value = 30, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    fun `a component that fails with a LinkageError fails the connect`() {
        ReproRedis.Nodes().use { nodes ->
            val id = storeElement(nodes)
            val codec = DecodeFailingCodec { throw NoSuchMethodError("The codec is outdated.") }

            val failure = assertFails { nodes.connect("node-a") { createSyncSet(id, codec) } }

            assertTrue(failure.isCausedBy<NoSuchMethodError>(), "the connect failed with $failure")
        }
    }

    /**
     * Lets node w store one element in a new set of [DecodeFailingCodec] and returns the set id.
     */
    private fun storeElement(nodes: ReproRedis.Nodes): String {
        val id = ReproRedis.uniqueId("failing")
        lateinit var set: SyncSet<String>
        nodes.connect("node-w") {
            set = createSyncSet(id, DecodeFailingCodec { error("Node w never decodes.") })
        }
        runBlocking { set.addAndAwait("element") }

        return id
    }

    private fun RedisApi.createHealthyCache(namespace: String): SimpleRedisCache<String, String> {
        return createSimpleRedisCache(
            namespace = namespace,
            serializer = String.serializer(),
            ttl = SHORT_TTL,
            negativeTtl = null,
        )
    }

    /**
     * Returns the part of an `XREAD` that names [streamKey].
     */
    private fun pollArguments(streamKey: String): String {
        return "\r\nSTREAMS\r\n\$${streamKey.length}\r\n$streamKey\r\n"
    }

    private inline fun <reified T : Throwable> Throwable.isCausedBy(): Boolean {
        return generateSequence(this) { failure -> failure.cause }.any { failure -> failure is T }
    }

    private fun ownersOfClient(proxy: ReproRedis.ReplyHoldingProxy): List<String> {
        val key = RedissonConnectionKey.of(proxy.redisUri)

        return SharedRedissonClientRegistry.instance.ownersOf(key)
    }

    private fun assertNoListeners(peer: RedisApi) {
        val topics = listOf("surf-redis:sync:wakeup", "__keyevent@*:del", "__keyevent@*:expired")
        val counts = topics.associateWith { topic ->
            peer.redisson.getTopic(topic, StringCodec.INSTANCE).countListeners()
        }

        assertEquals(expected = topics.associateWith { 0 }, actual = counts)
    }

    /**
     * Asserts that no poll and no TTL refresh of a component whose key contains [id] reaches the
     * proxy any more.
     */
    private fun assertNoFurtherRequest(proxy: ReproRedis.ReplyHoldingProxy, id: String) {
        Thread.sleep(IN_FLIGHT_WINDOW.inWholeMilliseconds)
        val requests = proxy.countRequestsContaining(id)

        val hasSentAgain = awaitCondition(QUIET_WINDOW) {
            proxy.countRequestsContaining(id) > requests
        }

        assertFalse(hasSentAgain, "a component of the failed connect still sends requests")
    }

    /**
     * A codec whose encoding works and whose [decode] runs [fail].
     */
    private class DecodeFailingCodec(private val fail: () -> Nothing) : RedisCodec<String> {
        override val codecId = "test:decode-failing"

        override fun encode(buffer: ByteBuf, value: String) {
            buffer.writeString(value)
        }

        override fun decode(buffer: ByteBuf): String = fail()
    }

    private companion object {
        /**
         * The shortest TTL that lets a component refresh it every second.
         */
        val SHORT_TTL = 3.seconds
        val IN_FLIGHT_WINDOW = 0.5.seconds
        val QUIET_WINDOW = 2.seconds
    }
}
