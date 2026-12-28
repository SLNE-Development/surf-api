package dev.slne.surf.api.paper.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.SurfCommandContext
import dev.slne.surf.api.command.fail
import io.papermc.paper.command.brigadier.CommandSourceStack
import net.kyori.adventure.text.Component
import org.bukkit.Location
import org.bukkit.command.CommandSender
import org.bukkit.entity.Entity
import org.bukkit.entity.Player

/**
 * One execution of a [PaperCommand].
 *
 * The `sender` is who issued the command; its permissions count. [executor] and [location] follow
 * `/execute`.
 */
typealias PaperCommandContext = SurfCommandContext<CommandSender>

/**
 * Paper's source of this execution.
 */
val PaperCommandContext.sourceStack: CommandSourceStack
    get() = brigadier.source as CommandSourceStack

/**
 * The entity the command runs as, or `null`, for example on the console.
 */
val PaperCommandContext.executor: Entity?
    get() = sourceStack.executor

/**
 * Where the command runs, with its world and rotation.
 */
val PaperCommandContext.location: Location
    get() = sourceStack.location

/**
 * Returns the [executor] if it is a player, or `null`.
 */
fun PaperCommandContext.playerOrNull(): Player? {
    return executor as? Player
}

/**
 * Returns the [executor] if it is a player.
 *
 * @throws CommandSyntaxException like Minecraft's own commands if it is none
 */
@Throws(CommandSyntaxException::class)
fun PaperCommandContext.playerOrThrow(): Player {
    return playerOrNull() ?: fail(Component.translatable("permissions.requires.player"))
}

/**
 * Returns the [executor], or `null` if there is none.
 */
fun PaperCommandContext.entityOrNull(): Entity? {
    return executor
}

/**
 * Returns the [executor].
 *
 * @throws CommandSyntaxException like Minecraft's own commands if there is none
 */
@Throws(CommandSyntaxException::class)
fun PaperCommandContext.entityOrThrow(): Entity {
    return executor ?: fail(Component.translatable("permissions.requires.entity"))
}
