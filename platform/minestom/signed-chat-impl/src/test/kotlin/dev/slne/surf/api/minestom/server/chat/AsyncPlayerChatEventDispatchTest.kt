package dev.slne.surf.api.minestom.server.chat

import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.event.onAsync
import dev.slne.surf.api.minestom.chat.AsyncPlayerChatEvent
import dev.slne.surf.api.minestom.server.chat.impl.ChatProcessor
import dev.slne.surf.api.minestom.server.chat.impl.signature.PlayerChatMessage
import dev.slne.surf.api.minestom.server.surfMinestomServer
import kotlinx.coroutines.*
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.play.PlayerChatMessagePacket
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import kotlin.coroutines.cancellation.CancellationException

/**
 * Checks how [AsyncPlayerChatEvent] listeners on the surf event bus are dispatched: listener order,
 * failure isolation and cancellation.
 */
@EnvTest
class AsyncPlayerChatEventDispatchTest {

    private fun withFeature(block: () -> Unit) {
        val api = surfMinestomServer { withSignedChat() }

        try {
            block()
        } finally {
            api.shutdown()
        }
    }

    private fun process(sender: Player, text: String) {
        runBlocking {
            ChatProcessor(sender, PlayerChatMessage.unsigned(sender.uuid, text)).process()
        }
    }

    @Test
    fun `listeners run by priority and in registration order within a priority`(
        env: Env,
    ) = withFeature {
        val sender = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
        val bus = SurfEventBus.instance
        val seen = ArrayList<String>()

        val subscriptions = listOf(
            bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.NORMAL) {
                seen += "normal-first"
            },
            bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.HIGH) {
                seen += "high"
            },
            bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.LOWEST) {
                seen += "lowest"
            },
            bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.NORMAL) {
                seen += "normal-second"
            },
        )

        try {
            process(sender, "order")
        } finally {
            for (subscription in subscriptions) {
                subscription.unsubscribe()
            }
        }

        assertEquals(listOf("lowest", "normal-first", "normal-second", "high"), seen)
    }

    @Test
    fun `a failing listener does not stop the next listeners or the delivery`(
        env: Env,
    ) = withFeature {
        val instance = env.createFlatInstance()
        val sender = env.createPlayer(instance, Pos.ZERO)
        val receiverConnection = env.createConnection()
        receiverConnection.connect(instance, Pos.ZERO)
        val packets = receiverConnection.trackIncoming(PlayerChatMessagePacket::class.java)
        val bus = SurfEventBus.instance
        val seen = ArrayList<String>()

        val failing = bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.LOW) {
            seen += "failing"
            error("broken listener")
        }
        val timingOut = bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.NORMAL) {
            seen += "timing-out"
            withTimeout(10) { delay(1_000) }
        }
        val following = bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.HIGH) {
            seen += "following"
        }

        try {
            process(sender, "isolated")
        } finally {
            failing.unsubscribe()
            timingOut.unsubscribe()
            following.unsubscribe()
        }

        assertEquals(listOf("failing", "timing-out", "following"), seen)
        packets.assertCount(1)
    }

    @Test
    fun `cancelling the event drops the message and skips later listeners`(env: Env) = withFeature {
        val instance = env.createFlatInstance()
        val sender = env.createPlayer(instance, Pos.ZERO)
        val receiverConnection = env.createConnection()
        receiverConnection.connect(instance, Pos.ZERO)
        val packets = receiverConnection.trackIncoming(PlayerChatMessagePacket::class.java)
        val bus = SurfEventBus.instance
        val seen = ArrayList<String>()

        val cancelling = bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.LOW) {
            seen += "cancelling"
            it.isCancelled = true
        }
        val skipped = bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.NORMAL) {
            seen += "skipped"
        }
        val observing = bus.onAsync<AsyncPlayerChatEvent>(
            priority = SurfEventPriority.MONITOR,
            ignoreCancelled = false,
        ) {
            seen += "observing"
        }

        try {
            process(sender, "dropped")
        } finally {
            cancelling.unsubscribe()
            skipped.unsubscribe()
            observing.unsubscribe()
        }

        assertEquals(listOf("cancelling", "observing"), seen)
        packets.assertEmpty()
    }

    @Test
    fun `cancelling the calling coroutine stops the dispatch and propagates`(
        env: Env,
    ) = withFeature {
        val sender = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
        val bus = SurfEventBus.instance
        val seen = ArrayList<String>()

        val cancellingCaller = bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.LOW) {
            seen += "cancelling-caller"
            currentCoroutineContext().cancel()
        }
        val unreached = bus.onAsync<AsyncPlayerChatEvent>(priority = SurfEventPriority.NORMAL) {
            seen += "unreached"
        }

        try {
            assertThrows(CancellationException::class.java) { process(sender, "stopped") }
        } finally {
            cancellingCaller.unsubscribe()
            unreached.unsubscribe()
        }

        assertEquals(listOf("cancelling-caller"), seen)
    }
}
