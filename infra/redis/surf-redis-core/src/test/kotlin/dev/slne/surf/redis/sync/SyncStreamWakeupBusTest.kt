package dev.slne.surf.redis.sync

import dev.slne.surf.redis.OwnedRedisApi
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.redisson.api.RTopic
import org.redisson.api.RedissonClient
import org.redisson.api.listener.MessageListener
import org.redisson.client.codec.StringCodec
import org.redisson.misc.CompletableFutureWrapper
import reactor.core.Disposable
import java.lang.ref.Reference
import java.lang.ref.WeakReference
import java.util.concurrent.CompletableFuture
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class SyncStreamWakeupBusTest {

    @Test
    fun `a wakeup reaches every subscriber of the stream except the publishing origin`() {
        ReproRedis.Nodes().use { nodes ->
            val streamKey = ReproRedis.uniqueId("wakeup-stream")
            val api = nodes.connect("plugin-a") {}
            val bus = SyncStreamWakeupBus.getInstance(api)
            runBlocking { bus.subscribe() }

            val ownWakeups = bus.registerWakeups(streamKey, "origin-own")
            val siblingWakeups = bus.registerWakeups(streamKey, "origin-sibling")

            bus.publish(streamKey, "origin-own")

            assertTrue(
                awaitCondition { siblingWakeups.tryReceive().isSuccess },
                "the sibling subscriber never received the wakeup",
            )
            assertTrue(ownWakeups.tryReceive().isFailure, "the publishing origin woke itself")
        }
    }

    @Test
    fun `disconnecting an api removes its wakeup listener from the shared client`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("wakeup")
            val otherApi = nodes.connect("plugin-b") { createSyncSet<Int>(id) }
            val before = wakeupListenerCount(otherApi)
            val structures = ArrayList<Any>()
            val api = nodes.connect("plugin-a") {
                structures += createSyncSet<Int>(id)
                structures += createSyncValue(id, 0)
            }
            assertEquals(before + 1, wakeupListenerCount(otherApi), "control: one listener per api")

            (api as OwnedRedisApi).disconnect()

            assertEquals(before, wakeupListenerCount(otherApi), "wakeup listeners after disconnect")
            Reference.reachabilityFence(structures)
        }
    }

    @Test
    fun `a structure collected before the connect keeps no wakeup listener`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("wakeup")
            val otherApi = nodes.connect("plugin-b") { createSyncSet<Int>(id) }
            val before = wakeupListenerCount(otherApi)
            lateinit var kept: Any
            val api = nodes.connect("plugin-a") {
                kept = createSyncSet<Int>(id)
                val dropped = WeakReference(createSyncValue(id, 0))
                val isCollected = awaitCondition {
                    System.gc()
                    dropped.get() == null
                }
                assertTrue(isCollected, "control: the dropped structure was collected")
            }
            assertEquals(before + 1, wakeupListenerCount(otherApi), "control: one listener per api")

            (api as OwnedRedisApi).disconnect()

            assertEquals(before, wakeupListenerCount(otherApi), "wakeup listeners after disconnect")
            Reference.reachabilityFence(kept)
        }
    }

    @Test
    fun `a structure disposed before the connect adds no wakeup listener`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("wakeup")
            val otherApi = nodes.connect("plugin-b") { createSyncSet<Int>(id) }
            val before = wakeupListenerCount(otherApi)
            lateinit var disposed: Any

            nodes.connect("plugin-a") {
                disposed = createSyncSet<Int>(id)
                (disposed as Disposable).dispose()
            }

            assertEquals(before, wakeupListenerCount(otherApi), "wakeup listeners after connect")
            Reference.reachabilityFence(disposed)
        }
    }

    @Test
    fun `a failed subscription does not fail the unregistration`() {
        val subscription = CompletableFuture.failedFuture<Int>(
            IllegalStateException("The subscription failed."),
        )
        val topic = mockk<RTopic> {
            every { addListenerAsync(String::class.java, any<MessageListener<String>>()) } returns
                CompletableFutureWrapper(subscription)
        }
        val client = mockk<RedissonClient> {
            every { getTopic(any<String>(), StringCodec.INSTANCE) } returns topic
        }
        val api = mockk<RedisApi> {
            every { rawRedisson } returns client
        }
        val bus = SyncStreamWakeupBus.getInstance(api)
        val wakeups = bus.registerWakeups("stream", "origin-own")
        assertFailsWith<IllegalStateException> { runBlocking { bus.subscribe() } }

        runBlocking { bus.unregister("stream", wakeups) }
    }

    private fun SyncStreamWakeupBus.registerWakeups(
        streamKey: String,
        originId: String,
    ): Channel<Unit> {
        val wakeups = Channel<Unit>(Channel.CONFLATED)
        register(streamKey, originId, wakeups)

        return wakeups
    }

    private fun wakeupListenerCount(api: RedisApi): Int {
        return api.redisson
            .getTopic("surf-redis:sync:wakeup", StringCodec.INSTANCE)
            .countListeners()
    }
}
