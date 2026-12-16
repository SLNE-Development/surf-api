package dev.slne.surf.api.minestom.server.impl.command

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.minestom.command.CommandAPI
import dev.slne.surf.api.minestom.command.argument.ArgumentDefinition
import dev.slne.surf.api.minestom.permission.MinestomPermissions
import dev.slne.surf.api.minestom.permission.PermissionProvider
import dev.slne.surf.api.minestom.server.impl.command.brigadier.NodeDeclaration
import dev.slne.surf.api.minestom.server.impl.command.brigadier.NodeDeclarations
import net.kyori.adventure.util.TriState
import net.minestom.server.command.CommandSender
import net.minestom.server.command.builder.CommandResult
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Player
import net.minestom.server.instance.Instance
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket
import net.minestom.server.network.player.GameProfile
import net.minestom.server.network.player.PlayerConnection
import net.minestom.testing.Env
import net.minestom.testing.TestConnection
import java.util.*
import java.util.concurrent.CompletableFuture

/**
 * Runs [input] as [sender] and reports whether a command executed.
 *
 * A rejected command (unknown, malformed, or hidden from [sender] for lack of permission) returns
 * `false` instead of throwing. The rejection is not reported to [sender]; use
 * [runCommandReporting] to observe the message a real command packet produces.
 */
internal fun runCommand(sender: CommandSender, input: String): Boolean = try {
    CommandAPI.execute(sender, input)
    true
} catch (failure: CommandSyntaxException) {
    false
}

/**
 * Runs [input] as [sender] through [CommandAPIHook], as the command manager does, reporting a
 * rejection to [sender], and returns whether a command executed.
 */
internal fun runCommandReporting(sender: CommandSender, input: String): Boolean {
    return CommandAPIHook.execute(sender, input)?.type == CommandResult.Type.SUCCESS
}

/**
 * Runs [input] as [sender] and returns the executed command's result value.
 */
internal fun runCommandForResult(sender: CommandSender, input: String): Int {
    return CommandAPI.execute(sender, input)
}

/**
 * Parses [input] with this argument's raw parser.
 */
internal fun <T> ArgumentDefinition<T>.read(sender: CommandSender, input: String): T {
    return rawType.parse(StringReader(input), sender)
}

/**
 * The node declaration a client receives for this argument.
 */
internal fun ArgumentDefinition<*>.declaration(): NodeDeclaration = NodeDeclarations().of(this)

/**
 * The command tree sent to [player]: Minestom's commands with the CommandAPI's merged in.
 */
internal fun declaredCommands(env: Env, player: Player): DeclareCommandsPacket {
    return env.process().command().createDeclareCommandsPacket(player)
}

/**
 * Runs [block] with a connected player that holds exactly [grantedPermissions] and a CommandAPI
 * platform installed for the duration of the call.
 */
internal inline fun withPlayer(
    env: Env,
    grantedPermissions: Set<String> = emptySet(),
    block: (Player) -> Unit,
) {
    env.process().connection().setPlayerProvider { connection, profile ->
        TestPermissionPlayer(connection, profile, grantedPermissions)
    }

    val platform = MinestomCommandAPIPlatform(env.process().command(), MinestomCommandOwnership())
    CommandAPI.installPlatform(platform)
    val instance = env.createEmptyInstance()
    var player: Player? = null

    try {
        val profile = GameProfile(UUID.randomUUID(), "Subject")
        player = connectPlayer(env.createConnection(profile), instance)
        block(player)
    } finally {
        try {
            player?.remove()
            platform.close()
        } finally {
            CommandAPI.uninstallPlatform(platform)
            env.process().connection().setPlayerProvider(null)
            env.destroyInstance(instance)
        }
    }
}

internal fun connectPlayer(connection: TestConnection, instance: Instance): Player {
    val connected = CompletableFuture<Player>()
    Thread.startVirtualThread {
        runCatching { connection.connect(instance, Pos.ZERO) }
            .onSuccess(connected::complete)
            .onFailure(connected::completeExceptionally)
    }

    return connected.join()
}

/**
 * A player holding exactly [grantedPermissions], resolved through [MinestomPermissions].
 *
 * Constructing one installs the test permission provider globally.
 */
internal class TestPermissionPlayer(
    connection: PlayerConnection,
    profile: GameProfile,
    val grantedPermissions: Set<String>,
) : Player(connection, profile) {
    init {
        MinestomPermissions.installProvider(TEST_PERMISSIONS)
    }
}

private val TEST_PERMISSIONS = PermissionProvider { player, permission ->
    TriState.byBoolean(
        (player as? TestPermissionPlayer)?.grantedPermissions?.contains(permission) == true,
    )
}
