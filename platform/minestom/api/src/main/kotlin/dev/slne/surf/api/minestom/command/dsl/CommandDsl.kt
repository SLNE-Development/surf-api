package dev.slne.surf.api.minestom.command.dsl

import dev.slne.surf.api.minestom.command.CommandAPICommand
import dev.slne.surf.api.minestom.command.CommandTree
import dev.slne.surf.api.minestom.command.RegisteredCommand

inline fun commandAPICommand(
    name: String,
    block: CommandAPICommand.() -> Unit = {},
): RegisteredCommand = CommandAPICommand(name).apply(block).register()

inline fun commandAPICommand(
    name: String,
    namespace: String,
    block: CommandAPICommand.() -> Unit = {},
): RegisteredCommand = CommandAPICommand(name).apply(block).register(namespace)

inline fun commandTree(
    name: String,
    block: CommandTree.() -> Unit = {},
): RegisteredCommand = CommandTree(name).apply(block).register()

inline fun commandTree(
    name: String,
    namespace: String,
    block: CommandTree.() -> Unit = {},
): RegisteredCommand = CommandTree(name).apply(block).register(namespace)

/**
 * Builds the subcommand [name] with [block] and attaches it to this command.
 *
 * A call inside the block of a subcommand attaches to that subcommand. The function returns
 * nothing: to build a subcommand apart from its parent, pass `CommandAPICommand(name)` to
 * [CommandAPICommand.withSubcommand].
 */
inline fun CommandAPICommand.subcommand(
    name: String,
    block: CommandAPICommand.() -> Unit = {},
) {
    withSubcommand(CommandAPICommand(name).apply(block))
}
