package dev.slne.surf.api.minestom.server.impl.command

import dev.slne.surf.api.minestom.command.CommandAPI
import dev.slne.surf.api.minestom.command.CommandAPICommand
import dev.slne.surf.api.minestom.command.argument.PlayerArgument
import dev.slne.surf.api.minestom.command.argument.PlayersArgument
import dev.slne.surf.api.minestom.command.dsl.anyExecutor
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Player
import net.minestom.server.instance.Instance
import net.minestom.server.network.player.GameProfile
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import net.minestom.testing.TestConnection
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.*
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicReference

/**
 * Guards against FR-0033: a player without `surf.command.selector` cannot locate or address other
 * players through `@` selectors.
 */
@EnvTest
class FR0033ReproTest {
    @Test
    fun `an unprivileged sender cannot locate another player with a positional selector`(env: Env) {
        withTwoUnprivilegedPlayers(env) { alpha, _ ->
            val target = AtomicReference<Player>()
            CommandAPICommand("probe-position")
                .withArguments(PlayerArgument("target"))
                .anyExecutor { _, arguments -> target.set(arguments.get("target")) }
                .register()

            assertTrue(
                runCommand(alpha, "probe-position Bravo"),
                "control: a plain player name must keep resolving",
            )
            target.set(null)

            val resolved = runCommand(alpha, "probe-position @p[x=100,y=64,z=100,distance=..2]")

            assertFalse(
                resolved,
                "a sender without any selector permission resolved ${target.get()?.username} " +
                    "through a positional selector",
            )
        }
    }

    @Test
    fun `an unprivileged sender cannot address every player with a selector`(env: Env) {
        withTwoUnprivilegedPlayers(env) { alpha, _ ->
            val targets = mutableListOf<Player>()
            CommandAPICommand("probe-everyone")
                .withArguments(PlayersArgument("targets"))
                .anyExecutor { _, arguments -> targets += arguments.get<List<Player>>("targets") }
                .register()

            val resolved = runCommand(alpha, "probe-everyone @a")

            assertFalse(
                resolved,
                "a sender without any selector permission targeted " +
                    "${targets.map(Player::getUsername)} through @a",
            )
            assertEquals(emptyList<Player>(), targets)
        }
    }

    private inline fun withTwoUnprivilegedPlayers(env: Env, block: (Player, Player) -> Unit) {
        env.process().connection().setPlayerProvider { connection, profile ->
            TestPermissionPlayer(connection, profile, emptySet())
        }

        val ownership = MinestomCommandOwnership()
        val platform = MinestomCommandAPIPlatform(env.process().command(), ownership)
        CommandAPI.installPlatform(platform)
        val instance = env.createEmptyInstance()
        var alpha: Player? = null
        var bravo: Player? = null

        try {
            val alphaConnection = env.createConnection(profile("Alpha"))
            val connectedAlpha = connect(alphaConnection, instance, Pos.ZERO)
            alpha = connectedAlpha
            check(env.tickWhile({ connectedAlpha.instance !== instance }, Duration.ofSeconds(1))) {
                "Alpha was not spawned in the requested test instance"
            }
            val bravoPosition = Pos(100.0, 64.0, 100.0)
            val bravoConnection = env.createConnection(profile("Bravo"))
            val connectedBravo = connect(bravoConnection, instance, bravoPosition)
            bravo = connectedBravo
            check(env.tickWhile({ connectedBravo.instance !== instance }, Duration.ofSeconds(1))) {
                "Bravo was not spawned in the requested test instance"
            }
            block(connectedAlpha, connectedBravo)
        } finally {
            try {
                bravo?.remove()
                alpha?.remove()
                platform.close()
            } finally {
                CommandAPI.uninstallPlatform(platform)
                env.process().connection().setPlayerProvider(null)
                env.destroyInstance(instance)
            }
        }
    }

    private fun connect(connection: TestConnection, instance: Instance, position: Pos): Player {
        val connected = CompletableFuture<Player>()
        Thread.startVirtualThread {
            runCatching { connection.connect(instance, position) }
                .onSuccess(connected::complete)
                .onFailure(connected::completeExceptionally)
        }

        return connected.join()
    }

    private fun profile(name: String) = GameProfile(UUID.randomUUID(), name)
}
