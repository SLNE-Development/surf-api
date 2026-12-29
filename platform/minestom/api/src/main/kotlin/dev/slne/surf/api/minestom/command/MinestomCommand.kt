package dev.slne.surf.api.minestom.command

import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.CommandScope
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.SurfCommandRegistry
import net.minestom.server.command.CommandSender
import dev.slne.surf.api.command.command as commonCommand

/**
 * A command of the command DSL on a Minestom server.
 *
 * A bean of this type registers itself before the `onEnable` hooks of its plugin run, and the
 * server offers it once the enable of the plugin succeeded, under its name and aliases in any
 * case. Its labels must differ from those of every other command of the server.
 *
 * ```kotlin
 * @Component
 * class WarpCommand(private val warps: WarpService) : MinestomCommand("warp") {
 *     override fun MinestomCommandScope.define() {
 *         val name = argument("name", word())
 *
 *         executes { warps.teleport(playerOrThrow(), name()) }
 *     }
 * }
 * ```
 */
typealias MinestomCommand = SurfCommand<CommandSender>

/**
 * Declares one node of a [MinestomCommand].
 */
typealias MinestomCommandScope = CommandScope<CommandSender>

/**
 * Registers the commands of one Minestom plugin, or of the server's own code.
 */
typealias MinestomCommandRegistry = SurfCommandRegistry<CommandSender>

/**
 * Returns the command [name] of a Minestom server, which [block] declares.
 *
 * It takes no effect until a [MinestomCommandRegistry] registers it.
 */
fun command(
    name: String,
    vararg aliases: String,
    block: MinestomCommandScope.() -> Unit,
): MinestomCommand {
    return commonCommand(name, *aliases, block = block)
}

/**
 * Declares a plain Brigadier node as an alternative of this block.
 *
 * [factory] is called once, when the command is registered. surf-api adds the node as it is: it
 * neither converts its failures nor guards a requirement of it or of a node below it, which must
 * not throw. A client is not told of a redirect of the node.
 *
 * @throws CommandDefinitionException after an argument without a block, or after a greedy or an
 *   optional argument
 */
@Throws(CommandDefinitionException::class)
fun MinestomCommandScope.node(factory: () -> CommandNode<MinestomCommandSource>) {
    rawNode(factory)
}
