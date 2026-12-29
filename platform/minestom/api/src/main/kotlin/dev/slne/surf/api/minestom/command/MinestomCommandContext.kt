package dev.slne.surf.api.minestom.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.SurfCommandContext
import dev.slne.surf.api.command.fail
import net.kyori.adventure.text.Component
import net.minestom.server.command.CommandSender
import net.minestom.server.coordinate.Pos
import net.minestom.server.entity.Entity
import net.minestom.server.entity.Player
import net.minestom.server.instance.Instance

/**
 * One execution of a [MinestomCommand].
 *
 * The `sender` is who issued the command; its permissions count.
 */
typealias MinestomCommandContext = SurfCommandContext<CommandSender>

/**
 * The source of this execution.
 */
val MinestomCommandContext.commandSource: MinestomCommandSource
    get() = brigadier.source as MinestomCommandSource

/**
 * The entity the command runs as, or `null`, for example on the console.
 */
val MinestomCommandContext.executor: Entity?
    get() = commandSource.executor

/**
 * Where the command runs.
 */
val MinestomCommandContext.position: Pos
    get() = commandSource.position

/**
 * The instance the command runs in, or `null` without one.
 */
val MinestomCommandContext.instance: Instance?
    get() = commandSource.instance

/**
 * Returns the [executor] if it is a player, or `null`.
 */
fun MinestomCommandContext.playerOrNull(): Player? {
    return executor as? Player
}

/**
 * Returns the [executor] if it is a player.
 *
 * @throws CommandSyntaxException like Minecraft's own commands if it is none
 */
@Throws(CommandSyntaxException::class)
fun MinestomCommandContext.playerOrThrow(): Player {
    return playerOrNull() ?: fail(Component.translatable("permissions.requires.player"))
}

/**
 * Returns the [executor], or `null` if there is none.
 */
fun MinestomCommandContext.entityOrNull(): Entity? {
    return executor
}

/**
 * Returns the [executor].
 *
 * @throws CommandSyntaxException like Minecraft's own commands if there is none
 */
@Throws(CommandSyntaxException::class)
fun MinestomCommandContext.entityOrThrow(): Entity {
    return executor ?: fail(Component.translatable("permissions.requires.entity"))
}
