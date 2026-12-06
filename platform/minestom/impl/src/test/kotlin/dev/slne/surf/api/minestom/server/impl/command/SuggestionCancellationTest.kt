package dev.slne.surf.api.minestom.server.impl.command

import dev.slne.surf.api.minestom.command.CommandAPI
import dev.slne.surf.api.minestom.command.dsl.commandTree
import dev.slne.surf.api.minestom.command.dsl.includeSuggestionsAsync
import dev.slne.surf.api.minestom.command.dsl.stringArgument
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Player
import net.minestom.server.event.EventNode
import net.minestom.server.instance.Instance
import net.minestom.server.network.packet.client.play.ClientTabCompletePacket
import net.minestom.server.network.packet.server.play.TabCompletePacket
import net.minestom.server.network.player.GameProfile
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import net.minestom.testing.TestConnection
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.*
import java.util.concurrent.CompletableFuture

@OptIn(ExperimentalCoroutinesApi::class)
@EnvTest
class SuggestionCancellationTest {

    @Test
    fun `a newer tab completion cancels the previous request of the same player`(
        env: Env,
    ) = runTest {
        val gate = CompletableDeferred<Unit>()

        withSuggestingPlayer(env, this, gate) { connection, player ->
            val packets = connection.trackIncoming(TabCompletePacket::class.java)

            for (transactionId in 1..3) {
                env.process().packetListener().processClientPacket(
                    ClientTabCompletePacket(transactionId, "/slow a$transactionId"),
                    player.playerConnection,
                )
                runCurrent()
            }

            assertEquals(1, activeSuggestionJobs())

            gate.complete(Unit)
            runCurrent()

            packets.assertSingle { packet -> assertEquals(3, packet.transactionId) }
            assertEquals(0, activeSuggestionJobs())
        }
    }

    @Test
    fun `a disconnecting player's pending tab completion is cancelled`(env: Env) = runTest {
        val gate = CompletableDeferred<Unit>()

        withSuggestingPlayer(env, this, gate) { connection, player ->
            val packets = connection.trackIncoming(TabCompletePacket::class.java)

            env.process().packetListener().processClientPacket(
                ClientTabCompletePacket(1, "/slow a"),
                player.playerConnection,
            )
            runCurrent()
            assertEquals(1, activeSuggestionJobs())

            player.remove()
            runCurrent()

            assertEquals(0, activeSuggestionJobs())
            gate.complete(Unit)
            runCurrent()
            packets.assertEmpty()
        }
    }

    private fun TestScope.activeSuggestionJobs(): Int {
        return coroutineContext.job.children.count { child -> child.isActive }
    }

    private suspend fun withSuggestingPlayer(
        env: Env,
        scope: TestScope,
        gate: CompletableDeferred<Unit>,
        block: suspend TestScope.(TestConnection, Player) -> Unit,
    ) {
        val manager = env.process().command()
        val ownership = MinestomCommandOwnership()
        val listener = MinestomSuggestionListener(ownership)
        val platform = MinestomCommandAPIPlatform(manager, ownership, suggestionScope = { scope })
        val node = EventNode.all("suggestion-cancellation-test")
        CommandAPI.installPlatform(platform)

        try {
            listener.register(node)
            env.process().eventHandler().addChild(node)

            commandTree("slow") {
                stringArgument("name") {
                    includeSuggestionsAsync {
                        gate.await()
                        listOf("alpha")
                    }
                    executes { _, _ -> }
                }
            }

            val instance = env.createEmptyInstance()
            var player: Player? = null

            try {
                val connection = env.createConnection(GameProfile(UUID.randomUUID(), "Typist"))
                player = connect(connection, instance)
                scope.block(connection, player)
            } finally {
                player?.remove()
                env.destroyInstance(instance)
            }
        } finally {
            try {
                platform.close()
            } finally {
                CommandAPI.uninstallPlatform(platform)
            }

            env.process().eventHandler().removeChild(node)
        }
    }

    private fun connect(connection: TestConnection, instance: Instance): Player {
        val player = CompletableFuture<Player>()
        Thread.startVirtualThread {
            runCatching { connection.connect(instance, Pos.ZERO) }
                .onSuccess(player::complete)
                .onFailure(player::completeExceptionally)
        }

        return player.join()
    }
}
