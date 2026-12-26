package dev.slne.surf.api.command.internal

import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.CommandArgument
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.SurfCommandContext
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * A command as it was declared. It is validated and never changes, so any thread can read it.
 *
 * @property description the text for the help of the platform, or `null` for none
 * @property root the literal of the command, named by its name and aliases
 */
@InternalSurfApi
class CommandDefinition<S : Audience>(
    val description: String?,
    val root: CommandNodeDefinition<S>,
)

/**
 * One node of a command.
 *
 * @property names the name of the argument, or the name and aliases of the literal
 * @property argument what the node reads, or `null` for a literal
 * @property permissions what a sender needs to use this node and what follows it
 * @property requirements what a sender has to fulfill in addition to [permissions]
 * @property children the nodes that can follow this one
 * @property rawNodes creates the plain Brigadier nodes that can follow this one as well, anew for
 *   every compilation; their source type is the one of the platform
 * @property executor what runs when the line ends at this node, or `null` if it cannot end here
 */
@InternalSurfApi
class CommandNodeDefinition<S : Audience>(
    val names: List<String>,
    val argument: CommandArgumentDefinition<S>?,
    val permissions: List<String>,
    val requirements: List<(S) -> Boolean>,
    val children: List<CommandNodeDefinition<S>>,
    val rawNodes: List<() -> CommandNode<*>>,
    val executor: CommandExecutorDefinition<S>?,
)

/**
 * Returns how the node with [names] and [argument] reads in the path of a command: the label of a
 * literal, `<name>` for a required argument and `[name]` for an optional one.
 */
@InternalSurfApi
fun pathSegment(names: List<String>, argument: CommandArgumentDefinition<*>?): String {
    return when {
        argument == null -> names.first()
        argument.isOptional -> "[${names.first()}]"
        else -> "<${names.first()}>"
    }
}

/**
 * One argument of a command line.
 *
 * @property handle reads the value in an execution
 * @property isSuspending whether reading the value or the default may suspend
 * @property default the value when the line ends before the argument, or `null` if the argument is
 *   required
 */
@InternalSurfApi
class CommandArgumentDefinition<S : Audience>(
    val handle: CommandArgument<*>,
    val type: CommandArgumentType<S, *>,
    val isSuspending: Boolean,
    val default: (suspend SurfCommandContext<S>.() -> Any?)?,
) {
    val isOptional: Boolean get() = default != null
}

/**
 * What runs at the end of a command line.
 *
 * Every node at which the line may end shares the instance.
 *
 * @property arguments the arguments of the whole line in order, the omitted optional ones included
 */
@InternalSurfApi
sealed class CommandExecutorDefinition<S : Audience>(
    val arguments: List<CommandArgumentDefinition<S>>,
)

/**
 * An executor that may suspend and reports 1.
 */
@InternalSurfApi
class SuspendingExecutorDefinition<S : Audience>(
    arguments: List<CommandArgumentDefinition<S>>,
    val block: suspend SurfCommandContext<S>.() -> Unit,
) : CommandExecutorDefinition<S>(arguments)

/**
 * An executor that returns the result of the command. None of its [arguments] suspends.
 */
@InternalSurfApi
class ResultExecutorDefinition<S : Audience>(
    arguments: List<CommandArgumentDefinition<S>>,
    val block: SurfCommandContext<S>.() -> Int,
) : CommandExecutorDefinition<S>(arguments)
