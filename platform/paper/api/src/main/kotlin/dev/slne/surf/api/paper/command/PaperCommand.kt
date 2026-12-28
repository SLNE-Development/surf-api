package dev.slne.surf.api.paper.command

import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.CommandScope
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.SurfCommandRegistry
import io.papermc.paper.command.brigadier.CommandSourceStack
import org.bukkit.command.CommandSender
import dev.slne.surf.api.command.command as commonCommand

/**
 * A command of a Paper plugin.
 *
 * A bean of this type registers itself before the `onEnable` hooks of its plugin run. Paper offers
 * it once all plugins are enabled, under its name and aliases and under each of them prefixed with
 * the namespace of its plugin. It replaces a vanilla command of the same name.
 *
 * ```kotlin
 * @Component
 * class WarpCommand(private val warps: WarpService) : PaperCommand("warp") {
 *     override fun PaperCommandScope.define() {
 *         val name = argument("name", word())
 *
 *         executes { warps.teleport(playerOrThrow(), name()) }
 *     }
 * }
 * ```
 */
typealias PaperCommand = SurfCommand<CommandSender>

/**
 * Declares one node of a [PaperCommand].
 */
typealias PaperCommandScope = CommandScope<CommandSender>

/**
 * Registers the commands of one Paper plugin.
 */
typealias PaperCommandRegistry = SurfCommandRegistry<CommandSender>

/**
 * Returns the command [name] of a Paper plugin, which [block] declares.
 *
 * It takes no effect until a [PaperCommandRegistry] registers it.
 */
fun command(
    name: String,
    vararg aliases: String,
    block: PaperCommandScope.() -> Unit,
): PaperCommand {
    return commonCommand(name, *aliases, block = block)
}

/**
 * Declares a plain Brigadier node as an alternative of this block.
 *
 * [factory] is called whenever Paper asks for the commands, so after every datapack reload, and
 * returns a new node each time. surf-api adds the node as it is: it neither converts its
 * failures nor guards a requirement of it or of a node below it. Paper calls such a requirement on
 * several threads, also with a placeholder sender to build its help, so it has to be thread-safe
 * and must not throw.
 *
 * @throws CommandDefinitionException after an argument without a block, or after a greedy or an
 *   optional argument
 */
@Throws(CommandDefinitionException::class)
fun PaperCommandScope.node(factory: () -> CommandNode<CommandSourceStack>) {
    rawNode(factory)
}
