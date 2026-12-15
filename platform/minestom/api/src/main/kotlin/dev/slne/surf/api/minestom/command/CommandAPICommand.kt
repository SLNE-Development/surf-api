/*
 * Substantially translated from CommandAPI 12.0.0 (https://github.com/CommandAPI/CommandAPI).
 * MIT License, Copyright (c) 2020 - 2022 Jorel Ali.
 * The complete license is distributed in META-INF/LICENSES/CommandAPI-LICENSE.txt.
 */
package dev.slne.surf.api.minestom.command

import dev.slne.surf.api.minestom.command.argument.*
import dev.slne.surf.api.minestom.command.exception.CommandValidationException
import dev.slne.surf.api.minestom.command.executor.CommandExecutable
import dev.slne.surf.api.minestom.command.executor.ExecutorDefinition
import dev.slne.surf.api.minestom.command.executor.ExecutorType
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.command.CommandSender
import java.util.*

@InternalSurfApi
data class CommandDefinition(
    val name: String,
    val aliases: Set<String>,
    val metadata: CommandMetadata,
    val paths: List<CommandPath>,
)

@InternalSurfApi
data class CommandPath(
    val arguments: List<ArgumentDefinition<*>>,
    val executors: List<ExecutorDefinition>,
    val permissions: Set<String>,
    val requirements: List<(CommandSender) -> Boolean>,
)

/**
 * Builder for a command made of a linear argument chain and optional subcommands.
 *
 * Executors added through [CommandExecutable] run after the last argument of the chain, or on the
 * command itself when no arguments are declared. Use [CommandTree] for branching argument
 * structures.
 *
 * Invalid configuration, such as a malformed name, a required argument after an optional one or a
 * non-terminal greedy argument, surfaces as [CommandValidationException] from [register].
 *
 * @property name label of the command; letters, digits, `.`, `_` and `-` only
 */
class CommandAPICommand(val name: String) : CommandExecutable<CommandAPICommand> {
    private val aliases = mutableListOf<String>()
    private val permissions = mutableSetOf<String>()
    private val requirements = mutableListOf<(CommandSender) -> Boolean>()
    private val arguments = mutableListOf<Argument<*>>()
    private val subcommands = mutableListOf<CommandAPICommand>()
    private val executors = mutableListOf<ExecutorDefinition>()

    private var shortDescription: String? = null
    private val fullDescription = mutableListOf<String>()
    private val usage = mutableListOf<String>()
    private var help: String? = null

    fun withAliases(vararg aliases: String): CommandAPICommand {
        return apply {
            this.aliases += aliases
        }
    }

    /**
     * Requires [permission] to use the command and all of its subcommands.
     *
     * Multiple calls accumulate and every permission is required. The console always passes;
     * players need all permissions; other senders pass only while no permission is declared.
     *
     * @throws CommandValidationException when [permission] is blank
     */
    fun withPermission(permission: String): CommandAPICommand {
        return apply {
            val normalized = permission.trim()

            if (normalized.isBlank()) {
                throw CommandValidationException("Command permission must not be blank")
            }

            permissions += normalized
        }
    }

    /**
     * Requires [requirement] to return `true` for the sender to use the command and its
     * subcommands. Multiple requirements accumulate and all must pass.
     */
    fun withRequirement(requirement: (CommandSender) -> Boolean): CommandAPICommand {
        return apply {
            requirements += requirement
        }
    }

    fun withArguments(vararg arguments: Argument<*>): CommandAPICommand {
        return apply {
            this.arguments += arguments
        }
    }

    /**
     * Appends [arguments] to the chain and marks each of them optional.
     */
    fun withOptionalArguments(vararg arguments: Argument<*>): CommandAPICommand {
        return apply {
            for (argument in arguments) {
                argument.setOptional(true)
            }

            this.arguments += arguments
        }
    }

    /**
     * Adds [subcommand], reachable by its name or aliases after this command's own arguments.
     *
     * @throws CommandValidationException when [subcommand] is this command; longer cycles are
     * rejected by [register]
     */
    fun withSubcommand(subcommand: CommandAPICommand): CommandAPICommand {
        return apply {
            if (subcommand === this) {
                throw CommandValidationException("A command cannot be its own subcommand")
            }

            subcommands += subcommand
        }
    }

    fun withSubcommands(vararg subcommands: CommandAPICommand): CommandAPICommand {
        return apply {
            subcommands.forEach(::withSubcommand)
        }
    }

    fun withShortDescription(description: String): CommandAPICommand {
        return apply {
            shortDescription = description
        }
    }

    fun withFullDescription(vararg description: String): CommandAPICommand {
        return apply {
            fullDescription.clear()
            fullDescription += description
        }
    }

    fun withUsage(vararg usage: String): CommandAPICommand {
        return apply {
            this.usage.clear()
            this.usage += usage
        }
    }

    fun withHelp(help: String): CommandAPICommand {
        return apply {
            this.help = help
        }
    }

    @InternalSurfApi
    override fun addExecutor(definition: ExecutorDefinition): CommandAPICommand {
        return apply {
            executors += definition
        }
    }

    @InternalSurfApi
    fun toDefinition(): CommandDefinition {
        val stack = Collections.newSetFromMap<CommandAPICommand>(IdentityHashMap())

        validateCommandLabels(name, aliases)

        val output = mutableListOf<CommandPath>()
        val rootPermissions = immutableSet(permissions)
        val rootRequirements = immutableList(requirements)

        if (arguments.isEmpty() && executors.isNotEmpty()) {
            output += commandPath(emptyList(), executors, rootPermissions, rootRequirements)
        }

        val subcommandNodes = mutableListOf<ArgumentTreeNode>()

        for (subcommand in subcommands) {
            subcommandNodes.addAll(subcommand.toSubcommandNodes(stack))
        }

        val rootNodes = if (arguments.isEmpty()) {
            subcommandNodes
        } else {
            val argumentNodes = mutableListOf<ArgumentTreeNode>()

            for (argument in arguments) {
                argumentNodes += argument.toTreeNode()
            }

            linearNodes(argumentNodes, executors, subcommandNodes)
        }

        for (node in rootNodes) {
            flatten(
                emptyList(),
                rootPermissions,
                rootRequirements,
                node,
                output,
            )
        }

        val paths = validateAndFreezePaths(output, name)

        return CommandDefinition(
            name = name,
            aliases = immutableSet(aliases),
            metadata = CommandMetadata.snapshot(shortDescription, fullDescription, usage, help),
            paths = paths,
        )
    }

    /**
     * Validates the command and registers it with the server.
     *
     * With a [namespace], the name and every alias are additionally registered as
     * `namespace:label`.
     *
     * @throws CommandValidationException when the command or [namespace] is invalid
     * @throws IllegalStateException when a label is already taken or the platform is not installed
     */
    fun register(namespace: String? = null): RegisteredCommand {
        return CommandAPI.register(toDefinition(), namespace)
    }

    private fun toSubcommandNodes(
        stack: MutableSet<CommandAPICommand>,
    ): List<ArgumentTreeNode> {
        if (!stack.add(this)) {
            throw CommandValidationException("Command '$name' contains a subcommand cycle")
        }

        try {
            validateCommandLabels(name, aliases)

            val nestedSubcommands = mutableListOf<ArgumentTreeNode>()

            for (subcommand in subcommands) {
                nestedSubcommands.addAll(subcommand.toSubcommandNodes(stack))
            }

            val body = if (arguments.isEmpty()) {
                emptyList()
            } else {
                val argumentNodes = mutableListOf<ArgumentTreeNode>()

                for (argument in arguments) {
                    argumentNodes += argument.toTreeNode()
                }

                linearNodes(argumentNodes, executors, nestedSubcommands)
            }

            val result = mutableListOf<ArgumentTreeNode>()
            result += createSubcommandNode(
                label = name,
                nestedSubcommands = nestedSubcommands,
                body = body,
            )

            for (alias in aliases) {
                result += createSubcommandNode(
                    label = alias,
                    nestedSubcommands = nestedSubcommands,
                    body = body,
                )
            }

            return result
        } finally {
            stack.remove(this)
        }
    }

    private fun createSubcommandNode(
        label: String,
        nestedSubcommands: List<ArgumentTreeNode>,
        body: List<ArgumentTreeNode>,
    ): ArgumentTreeNode {
        return ArgumentTreeNode(
            argument = subcommandLiteral(label),
            executors = if (arguments.isEmpty()) immutableList(executors) else emptyList(),
            children = if (arguments.isEmpty()) nestedSubcommands else body,
            permissions = immutableSet(permissions),
            requirements = immutableList(requirements),
        )
    }

    /**
     * The literal that selects this subcommand, carrying the subcommand's own permissions and
     * requirements so that they hide the literal from senders that fail them.
     */
    private fun subcommandLiteral(label: String): ArgumentDefinition<String> {
        val literal = LiteralArgument(label)
        permissions.forEach(literal::withPermission)
        requirements.forEach(literal::withRequirement)

        return literal.toDefinition()
    }
}

internal fun validateCommandLabels(name: String, aliases: Collection<String>) {
    validateCommandLabel(name, "name")

    val normalized = mutableSetOf<String>()
    normalized += name.lowercase(Locale.ROOT)

    for (alias in aliases) {
        validateCommandLabel(alias, "alias")

        if (!normalized.add(alias.lowercase(Locale.ROOT))) {
            throw CommandValidationException("Command name and aliases must be unique")
        }
    }
}

private fun validateCommandLabel(label: String, kind: String) {
    if (!COMMAND_NAME_PATTERN.matches(label)) {
        throw CommandValidationException(
            "Command $kind '$label' must contain only letters, digits, '.', '_' or '-'",
        )
    }
}

internal fun linearNodes(
    arguments: List<ArgumentTreeNode>,
    terminalExecutors: Collection<ExecutorDefinition>,
    terminalChildren: List<ArgumentTreeNode>,
): List<ArgumentTreeNode> {
    var suffix = terminalChildren

    for (index in arguments.indices.reversed()) {
        val node = arguments[index]
        val executors = if (index == arguments.lastIndex) {
            val combined = mutableListOf<ExecutorDefinition>()

            combined.addAll(node.executors)
            combined.addAll(terminalExecutors)

            immutableList(combined)
        } else {
            node.executors
        }

        val children = mutableListOf<ArgumentTreeNode>()

        children.addAll(node.children)
        children.addAll(suffix)

        suffix = listOf(
            node.copy(
                executors = executors,
                children = immutableList(children),
            ),
        )
    }

    return suffix
}

internal fun flatten(
    prefix: List<ArgumentDefinition<*>>,
    inheritedPermissions: Set<String>,
    inheritedRequirements: List<(CommandSender) -> Boolean>,
    node: ArgumentTreeNode,
    output: MutableList<CommandPath>,
) {
    val path = mutableListOf<ArgumentDefinition<*>>()
    path.addAll(prefix)
    path += node.argument

    val permissions = mutableSetOf<String>()
    permissions.addAll(inheritedPermissions)
    permissions.addAll(node.permissions)

    val requirements = mutableListOf<(CommandSender) -> Boolean>()
    requirements.addAll(inheritedRequirements)
    requirements.addAll(node.requirements)

    val immutablePath = immutableList(path)
    val immutablePermissions = immutableSet(permissions)
    val immutableRequirements = immutableList(requirements)

    if (node.executors.isNotEmpty()) {
        output += commandPath(
            immutablePath,
            node.executors,
            immutablePermissions,
            immutableRequirements,
        )
    }

    for (child in node.children) {
        flatten(
            immutablePath,
            immutablePermissions,
            immutableRequirements,
            child,
            output,
        )
    }
}

internal fun validateAndFreezePaths(
    paths: List<CommandPath>,
    commandName: String,
): List<CommandPath> {
    if (paths.isEmpty()) {
        throw CommandValidationException("Command '$commandName' has no executable paths")
    }

    for (path in paths) {
        val names = mutableSetOf<String>()

        for (argument in path.arguments) {
            if (argument.kind !is ArgumentKind.Literal && !names.add(argument.nodeName)) {
                throw CommandValidationException(
                    "Executable path contains duplicate argument node names",
                )
            }
        }

        val firstOptional = path.arguments.indexOfFirst { argument -> argument.optional }
        if (
            firstOptional >= 0 &&
            path.arguments
                .subList(firstOptional, path.arguments.size)
                .any { argument -> !argument.optional }
        ) {
            throw CommandValidationException("Required arguments cannot follow optional arguments")
        }
        val greedyIndex = path.arguments.indexOfFirst { argument -> argument.isGreedy }

        if (greedyIndex >= 0 && greedyIndex != path.arguments.lastIndex) {
            throw CommandValidationException("Greedy arguments must be terminal")
        }

        val executorTypes = mutableSetOf<ExecutorType>()

        for (executor in path.executors) {
            if (!executorTypes.add(executor.type)) {
                throw CommandValidationException(
                    "Executable path contains equal-specificity executor conflicts",
                )
            }
        }
    }

    validateNoMergeConflicts(paths, commandName)

    return immutableList(paths)
}

/**
 * Rejects sibling paths that the command tree would merge into one node with a conflict.
 *
 * Paths share a node when they agree on the node names of the whole prefix. Sharing is valid when
 * the arguments of one node are of the same kind and at most one path executes there; otherwise
 * the first node would silently win its type and the later executor would replace the earlier one.
 */
private fun validateNoMergeConflicts(paths: List<CommandPath>, commandName: String) {
    val root = PathNode(null)

    for (path in paths) {
        val firstOptional = path.arguments.indexOfFirst { argument -> argument.optional }
        val executableDepths = if (firstOptional == -1) {
            path.arguments.size..path.arguments.size
        } else {
            firstOptional..path.arguments.size
        }

        var node = root

        if (0 in executableDepths) {
            node.claimExecutor(commandName)
        }

        path.arguments.forEachIndexed { index, argument ->
            val name = argument.treeName()
            val existing = node.children[name]
            val child = if (existing == null) {
                PathNode(argument, node, name).also { created -> node.children[name] = created }
            } else {
                if (existing.argument?.kind != argument.kind) {
                    throw CommandValidationException(
                        "Command '$commandName' declares conflicting arguments named '$name' " +
                            "at '${existing.describe()}'",
                    )
                }

                existing
            }

            node = child

            if (index + 1 in executableDepths) {
                node.claimExecutor(commandName)
            }
        }
    }
}

/**
 * Name under which the command tree registers this argument: the keyword of a literal, otherwise
 * the argument name.
 */
private fun ArgumentDefinition<*>.treeName(): String {
    return (kind as? ArgumentKind.Literal)?.literal ?: nodeName
}

private class PathNode(
    val argument: ArgumentDefinition<*>?,
    private val parent: PathNode? = null,
    private val name: String? = null,
) {
    val children = mutableMapOf<String, PathNode>()
    private var executes = false

    fun claimExecutor(commandName: String) {
        if (executes) {
            throw CommandValidationException(
                "Command '$commandName' declares more than one executable path ending at " +
                    "'${describe()}'",
            )
        }

        executes = true
    }

    fun describe(): String {
        val names = mutableListOf<String>()
        var node: PathNode? = this

        while (node?.name != null) {
            names += node.name
            node = node.parent
        }

        names.reverse()

        return if (names.isEmpty()) "<command>" else names.joinToString(" ")
    }
}

private fun commandPath(
    arguments: Collection<ArgumentDefinition<*>>,
    executors: Collection<ExecutorDefinition>,
    permissions: Collection<String>,
    requirements: Collection<(CommandSender) -> Boolean>,
): CommandPath {
    return CommandPath(
        arguments = immutableList(arguments),
        executors = immutableList(executors),
        permissions = immutableSet(permissions),
        requirements = immutableList(requirements),
    )
}

internal fun <T> immutableList(
    values: Collection<T>,
): List<T> = values.toList()

internal fun <T> immutableSet(
    values: Collection<T>,
): Set<T> = values.toSet()

private val COMMAND_NAME_PATTERN = Regex("""[\p{L}\p{N}_.-]+""")
