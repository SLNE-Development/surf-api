package dev.slne.surf.api.velocity.server.command

import com.mojang.brigadier.suggestion.Suggestions
import com.velocitypowered.api.event.connection.DisconnectEvent
import com.velocitypowered.api.proxy.Player
import dev.slne.surf.api.velocity.command.args.SuggestionRequests
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SuggestionDisconnectListenerTest {

    private val listener = SuggestionDisconnectListener()

    @Test
    fun `a disconnect cancels the pending suggestions of the player only`() {
        val player = mockk<Player>()
        val otherPlayer = mockk<Player>()
        val pending = CompletableFuture<Suggestions>()
        val otherPending = CompletableFuture<Suggestions>()
        SuggestionRequests.track(player, "/cmd a", this, pending)
        SuggestionRequests.track(otherPlayer, "/cmd a", this, otherPending)

        listener.onDisconnect(disconnectOf(player))

        assertTrue(pending.isCancelled)
        assertFalse(otherPending.isDone)

        otherPending.cancel(true)
    }

    private fun disconnectOf(player: Player): DisconnectEvent {
        val event = mockk<DisconnectEvent>()
        every { event.player } returns player

        return event
    }
}
