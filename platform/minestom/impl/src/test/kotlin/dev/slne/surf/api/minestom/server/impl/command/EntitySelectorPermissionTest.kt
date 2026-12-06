package dev.slne.surf.api.minestom.server.impl.command

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.minestom.command.CommandAPI
import dev.slne.surf.api.minestom.command.CommandAPICommand
import dev.slne.surf.api.minestom.command.argument.EntitiesArgument
import dev.slne.surf.api.minestom.command.argument.PlayerArgument
import dev.slne.surf.api.minestom.command.argument.PlayersArgument
import dev.slne.surf.api.minestom.command.dsl.anyExecutor
import net.minestom.server.command.CommandSender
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
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.*
import java.util.concurrent.CompletableFuture

@EnvTest
class EntitySelectorPermissionTest {
    private val connections = HashMap<Player, TestConnection>()

    @Test
    fun `a player without the selector permission cannot write any selector`(env: Env) {
        withSelectorPlayers(env) { unprivileged, _, _ ->
            val players = PlayersArgument("targets").toDefinition().rawType
            val entities = EntitiesArgument("targets", allowEmpty = true).toDefinition().rawType

            val inputs = listOf("@a", "@s", "@p[distance=..2]", "@e[type=minecraft:creeper]", "@x")

            for (input in inputs) {
                val failure = assertThrows(CommandSyntaxException::class.java) {
                    entities.parse(StringReader(input), unprivileged)
                }

                assertEquals("Selector not allowed", failure.rawMessage.string, input)
                assertEquals(0, failure.cursor, input)
            }

            val playersFailure = assertThrows(CommandSyntaxException::class.java) {
                players.parse(StringReader("@a"), unprivileged)
            }

            assertEquals("Selector not allowed", playersFailure.rawMessage.string)
        }
    }

    @Test
    fun `a player without the selector permission can still name a player`(env: Env) {
        withSelectorPlayers(env) { unprivileged, privileged, _ ->
            val raw = PlayerArgument("target").toDefinition().rawType

            assertSame(privileged, raw.parse(StringReader("Bravo"), unprivileged))
        }
    }

    @Test
    fun `a player with the selector permission and the console can write selectors`(env: Env) {
        withSelectorPlayers(env) { unprivileged, privileged, console ->
            val raw = PlayersArgument("targets").toDefinition().rawType

            for (sender in listOf(privileged, console)) {
                val targets = raw.parse(StringReader("@a"), sender)

                assertEquals(setOf(unprivileged, privileged), targets.toSet())
            }
        }
    }

    @Test
    fun `tab completion offers selectors only to a sender that may write them`(env: Env) {
        withSelectorPlayers(env) { unprivileged, privileged, _ ->
            CommandAPICommand("probe-targets")
                .withArguments(PlayersArgument("targets"))
                .anyExecutor { _, _ -> }
                .register()

            val withoutPermission = tabComplete(env, unprivileged, "/probe-targets @")
            val withPermission = tabComplete(env, privileged, "/probe-targets @")

            assertEquals(emptyList<String>(), withoutPermission)
            assertTrue("@a" in withPermission, withPermission.toString())
            assertEquals(listOf("Bravo"), tabComplete(env, unprivileged, "/probe-targets Br"))
        }
    }

    @Test
    fun `a denied selector stops the suggestions of the arguments after it`(env: Env) {
        withSelectorPlayers(env) { unprivileged, privileged, _ ->
            CommandAPICommand("probe-then")
                .withArguments(PlayersArgument("targets"), PlayerArgument("other"))
                .anyExecutor { _, _ -> }
                .register()

            val denied = tabComplete(env, unprivileged, "/probe-then @a B")
            val allowed = tabComplete(env, privileged, "/probe-then @a B")

            assertEquals(emptyList<String>(), denied)
            assertEquals(listOf("Bravo"), allowed)
        }
    }

    @Test
    fun `executing a command with a denied selector fails without running it`(env: Env) {
        withSelectorPlayers(env) { unprivileged, privileged, console ->
            var executions = 0
            CommandAPICommand("probe-run")
                .withArguments(PlayersArgument("targets"))
                .anyExecutor { _, _ -> executions++ }
                .register()

            assertFalse(runCommand(unprivileged, "probe-run @a"))
            assertTrue(runCommand(privileged, "probe-run @a"))
            assertTrue(runCommand(console, "probe-run @a"))
            assertEquals(2, executions)
        }
    }

    private fun tabComplete(env: Env, player: Player, text: String): List<String> {
        val connection = connections.getValue(player)
        val packets = connection.trackIncoming(TabCompletePacket::class.java)

        env.process().packetListener().processClientPacket(
            ClientTabCompletePacket(1, text),
            player.playerConnection,
        )

        return packets.collect()
            .single()
            .matches()
            .map { match -> match.match() }
    }

    private inline fun withSelectorPlayers(
        env: Env,
        block: (Player, Player, CommandSender) -> Unit,
    ) {
        val permissionsByName = mapOf("Bravo" to setOf("surf.command.selector"))
        env.process().connection().setPlayerProvider { connection, profile ->
            TestPermissionPlayer(
                connection,
                profile,
                permissionsByName[profile.name].orEmpty(),
            )
        }

        val ownership = MinestomCommandOwnership()
        val platform = MinestomCommandAPIPlatform(env.process().command(), ownership)
        val node = EventNode.all("entity-selector-permission-test")
        MinestomSuggestionListener(ownership).register(node)
        env.process().eventHandler().addChild(node)
        CommandAPI.installPlatform(platform)
        val instance = env.createEmptyInstance()
        var unprivileged: Player? = null
        var privileged: Player? = null

        try {
            val connectedUnprivileged = connect("Alpha", env, instance)
            unprivileged = connectedUnprivileged
            check(env.tickWhile({ connectedUnprivileged.instance !== instance }, SPAWN_TIMEOUT)) {
                "Alpha was not spawned in the requested test instance"
            }
            val connectedPrivileged = connect("Bravo", env, instance)
            privileged = connectedPrivileged
            check(env.tickWhile({ connectedPrivileged.instance !== instance }, SPAWN_TIMEOUT)) {
                "Bravo was not spawned in the requested test instance"
            }

            block(connectedUnprivileged, connectedPrivileged, env.process().command().consoleSender)
        } finally {
            try {
                privileged?.remove()
                unprivileged?.remove()
                platform.close()
            } finally {
                CommandAPI.uninstallPlatform(platform)
                env.process().eventHandler().removeChild(node)
                env.process().connection().setPlayerProvider(null)
                env.destroyInstance(instance)
            }
        }
    }

    private fun connect(name: String, env: Env, instance: Instance): Player {
        val connection = env.createConnection(profile(name))
        val connected = CompletableFuture<Player>()
        Thread.startVirtualThread {
            runCatching { connection.connect(instance, Pos.ZERO) }
                .onSuccess(connected::complete)
                .onFailure(connected::completeExceptionally)
        }

        val player = connected.join()
        connections[player] = connection

        return player
    }

    private fun profile(name: String) = GameProfile(UUID.randomUUID(), name)

    private companion object {
        val SPAWN_TIMEOUT: Duration = Duration.ofSeconds(1)
    }
}
