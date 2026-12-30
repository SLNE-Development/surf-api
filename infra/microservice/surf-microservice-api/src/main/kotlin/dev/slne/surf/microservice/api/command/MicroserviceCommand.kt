package dev.slne.surf.microservice.api.command

import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.CommandScope
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.SurfCommandRegistry
import dev.slne.surf.api.command.command as commonCommand

/**
 * A command of the command DSL in a microservice.
 *
 * A bean of this type registers itself before the `onEnable` hooks run. The console and
 * `microservicectl` offer it once the microservice is enabled, under its name and aliases in any
 * case. Its labels must differ from those of every other command of the microservice; a built-in
 * command with one of them is not offered then.
 *
 * ```kotlin
 * @Component
 * class BansCommand(private val bans: BanRepository) : MicroserviceCommand("bans", "b") {
 *     override fun MicroserviceCommandScope.define() {
 *         val player = argument("player", uuid())
 *
 *         executes { sendReply { info("Active bans: ${bans.count(player())}") } }
 *     }
 * }
 * ```
 */
public typealias MicroserviceCommand = SurfCommand<MicroserviceCommandSender>

/**
 * Declares one node of a [MicroserviceCommand].
 */
public typealias MicroserviceCommandScope = CommandScope<MicroserviceCommandSender>

/**
 * Registers the commands of a microservice.
 */
public typealias MicroserviceCommandRegistry = SurfCommandRegistry<MicroserviceCommandSender>

/**
 * Returns the command [name] of a microservice, which [block] declares.
 *
 * It takes no effect until a [MicroserviceCommandRegistry] registers it.
 */
public fun command(
    name: String,
    vararg aliases: String,
    block: MicroserviceCommandScope.() -> Unit,
): MicroserviceCommand {
    return commonCommand(name, *aliases, block = block)
}

/**
 * Declares a plain Brigadier node as an alternative of this block.
 *
 * [factory] is called once, when the command is offered. surf-api adds the node as it is: it
 * neither converts its failures nor guards a requirement of it or of a node below it, which must
 * not throw.
 *
 * @throws CommandDefinitionException after an argument without a block, or after a greedy or an
 *   optional argument
 */
@Throws(CommandDefinitionException::class)
public fun MicroserviceCommandScope.node(factory: () -> CommandNode<MicroserviceCommandSender>) {
    rawNode(factory)
}
