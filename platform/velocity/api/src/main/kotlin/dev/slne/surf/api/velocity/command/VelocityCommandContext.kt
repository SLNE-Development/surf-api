package dev.slne.surf.api.velocity.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.velocitypowered.api.command.BrigadierCommand
import com.velocitypowered.api.command.CommandSource
import com.velocitypowered.api.proxy.Player
import dev.slne.surf.api.command.SurfCommandContext
import dev.slne.surf.api.command.fail
import net.kyori.adventure.text.Component

/**
 * The result of an `executesResult` executor that sends the line on to the backend server of the
 * player, as if the proxy did not have the command.
 *
 * `executes` always reports 1, so it cannot forward. A line of the console is not sent anywhere.
 */
const val FORWARD_TO_SERVER: Int = BrigadierCommand.FORWARD

/**
 * One execution of a [VelocityCommand].
 *
 * The `sender` is the source of the command; a proxy has no `/execute`.
 */
typealias VelocityCommandContext = SurfCommandContext<CommandSource>

/**
 * Returns the `sender` if it is a player, or `null`.
 */
fun VelocityCommandContext.playerOrNull(): Player? {
    return sender as? Player
}

/**
 * Returns the `sender` if it is a player.
 *
 * @throws CommandSyntaxException like Minecraft's own commands if it is none
 */
@Throws(CommandSyntaxException::class)
fun VelocityCommandContext.playerOrThrow(): Player {
    return playerOrNull() ?: fail(Component.translatable("permissions.requires.player"))
}
