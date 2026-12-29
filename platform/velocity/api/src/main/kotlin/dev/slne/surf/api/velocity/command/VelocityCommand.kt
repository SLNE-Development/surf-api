package dev.slne.surf.api.velocity.command

import com.mojang.brigadier.tree.CommandNode
import com.velocitypowered.api.command.CommandSource
import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.CommandScope
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.SurfCommandRegistry
import dev.slne.surf.api.command.command as commonCommand

/**
 * A command of a Velocity plugin.
 *
 * A bean of this type registers itself before the `onEnable` hooks of its plugin run, and the proxy
 * offers it once the enable of the plugin succeeded, under its name and aliases in any case. It
 * replaces a command of the proxy with the same label. An executor runs on the executor of its
 * plugin.
 *
 * ```kotlin
 * @Component
 * class HubCommand : VelocityCommand("hub") {
 *     override fun VelocityCommandScope.define() {
 *         val target = argument("server", server())
 *
 *         executes { playerOrThrow().createConnectionRequest(target()).fireAndForget() }
 *     }
 * }
 * ```
 */
typealias VelocityCommand = SurfCommand<CommandSource>

/**
 * Declares one node of a [VelocityCommand].
 */
typealias VelocityCommandScope = CommandScope<CommandSource>

/**
 * Registers the commands of one Velocity plugin.
 */
typealias VelocityCommandRegistry = SurfCommandRegistry<CommandSource>

/**
 * Returns the command [name] of a Velocity plugin, which [block] declares.
 *
 * It takes no effect until a [VelocityCommandRegistry] registers it.
 */
fun command(
    name: String,
    vararg aliases: String,
    block: VelocityCommandScope.() -> Unit,
): VelocityCommand {
    return commonCommand(name, *aliases, block = block)
}

/**
 * Declares a plain Brigadier node as an alternative of this block.
 *
 * [factory] is called once, when the command is registered. surf-api adds the node as it is: it
 * neither converts its failures nor guards a requirement of it or of a node below it, and a command
 * of such a node runs on an executor of the proxy instead of the plugin's. The proxy calls a
 * requirement on its network threads, so it has to be thread-safe, must not block and must not
 * throw.
 *
 * @throws CommandDefinitionException after an argument without a block, or after a greedy or an
 *   optional argument
 */
@Throws(CommandDefinitionException::class)
fun VelocityCommandScope.node(factory: () -> CommandNode<CommandSource>) {
    rawNode(factory)
}
