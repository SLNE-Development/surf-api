package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import org.junit.jupiter.api.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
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
            bus.register(streamKey, "origin-own")
                .asFlux()
                .subscribe { ownWakeups.incrementAndGet() }
            bus.register(streamKey, "origin-sibling")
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
}
