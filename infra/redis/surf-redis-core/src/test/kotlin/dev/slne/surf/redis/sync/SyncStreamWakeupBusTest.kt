package dev.slne.surf.redis.sync

import dev.slne.surf.redis.OwnedRedisApi
import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import org.redisson.api.RTopicReactive
import org.redisson.api.RedissonReactiveClient
import org.redisson.api.listener.MessageListener
import org.redisson.client.codec.StringCodec
import reactor.core.Disposable
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import java.lang.ref.Reference
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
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
            bus.init().block()

            val ownWakeups = AtomicInteger()
            val siblingWakeups = AtomicInteger()
            bus.registerSink(streamKey, "origin-own")
                .asFlux()
                .subscribe { ownWakeups.incrementAndGet() }
            bus.registerSink(streamKey, "origin-sibling")
                .asFlux()
                .subscribe { siblingWakeups.incrementAndGet() }

            bus.publish(streamKey, "origin-own")

            assertTrue(
                awaitCondition { siblingWakeups.get() == 1 },
                "the sibling subscriber never received the wakeup",
            )
            assertEquals(0, ownWakeups.get(), "the publishing origin woke itself")
        }
    }

    @Test
    fun `a wakeup that arrives while another one is delivered is delivered too`() {
        ReproRedis.Nodes().use { nodes ->
            val streamKey = ReproRedis.uniqueId("wakeup-stream")
            val bus = SyncStreamWakeupBus.getInstance(nodes.connect("plugin-a") {})
            val delivering = CountDownLatch(1)
            val release = CountDownLatch(1)
            val wakeups = AtomicInteger()
            bus.registerSink(streamKey, "origin-own")
                .asFlux()
                .subscribe {
                    if (wakeups.incrementAndGet() == 1) {
                        delivering.countDown()
                        release.await(5, TimeUnit.SECONDS)
                    }
                }
            val message = "$streamKey\u0000origin-sibling"

            val first = thread { deliver(bus, message) }
            assertTrue(delivering.await(5, TimeUnit.SECONDS), "control: the first wakeup arrived")
            val second = thread { deliver(bus, message) }
            second.join(500)
            release.countDown()
            first.join(5_000)
            second.join(5_000)

            assertEquals(2, wakeups.get(), "delivered wakeups")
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
        val topic = mockk<RTopicReactive> {
            every { addListener(String::class.java, any<MessageListener<String>>()) } returns
                Mono.error(IllegalStateException("The subscription failed."))
        }
        val client = mockk<RedissonReactiveClient> {
            every { getTopic(any<String>(), StringCodec.INSTANCE) } returns topic
        }
        val api = mockk<RedisApi> {
            every { rawRedissonReactive } returns client
        }
        val bus = SyncStreamWakeupBus.getInstance(api)
        val sink = bus.registerSink("stream", "origin-own")
        assertFailsWith<IllegalStateException> { bus.init().block() }

        bus.unregister("stream", sink).block()
    }

    private fun SyncStreamWakeupBus.registerSink(
        streamKey: String,
        originId: String,
    ): Sinks.Many<Unit> {
        val sink = createSink()
        register(streamKey, originId, sink)

        return sink
    }

    /**
     * Hands [message] to [bus] as its topic listener does.
     */
    private fun deliver(bus: SyncStreamWakeupBus, message: String) {
        val method = SyncStreamWakeupBus::class.java
            .getDeclaredMethod("handleWakeup", String::class.java)
        method.isAccessible = true

        method.invoke(bus, message)
    }

    private fun wakeupListenerCount(api: RedisApi): Int {
        return api.redisson
            .getTopic("surf-redis:sync:wakeup", StringCodec.INSTANCE)
            .countListeners()
    }
}
