package dev.slne.surf.api.command.impl

import com.mojang.brigadier.Command
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.suggestion.SuggestionProvider
import com.mojang.brigadier.tree.CommandNode
import com.mojang.brigadier.tree.LiteralCommandNode
import dev.slne.surf.api.command.CommandDefinitionException
import dev.slne.surf.api.command.SurfCommand
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.suggestion.SuggestionRequests
import dev.slne.surf.api.command.impl.suggestion.SuggestionRunner
import dev.slne.surf.api.command.internal.ArgumentSyntax
import dev.slne.surf.api.command.internal.CommandArgumentDefinition
import dev.slne.surf.api.command.internal.CommandNodeDefinition
import dev.slne.surf.api.command.internal.pathSegment
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience

/**
 * Builds the Brigadier nodes for the commands of one [owner].
 *
 * @param Source the source type of the platform's Brigadier nodes
 * @param S the sender type of the platform
 * @param requests the pending suggestion requests of the platform
 */
@InternalSurfApi
class CommandCompiler<Source, S : Audience>(
    private val platform: CommandPlatform<Source, S>,
    private val invoker: CommandInvoker<Source, S>,
    private val owner: CommandOwner,
    private val requests: SuggestionRequests,
) {
    /**
     * Returns new nodes for [command]: one literal for its name and one for each alias, in this
     * order and with the same children. Its raw nodes are added as they are.
     *
     * @throws CommandDefinitionException if the definition of [command] is wrong, or if a raw node
     *   takes the name of a node beside it
     */
    @Throws(CommandDefinitionException::class)
    fun compile(command: SurfCommand<S>): List<LiteralCommandNode<Source>> {
        val root = command.definition.root

        return compileLiterals(root, earlier = emptyList(), path = "/${segmentOf(root)}")
    }

    private fun compileLiterals(
        node: CommandNodeDefinition<S>,
        earlier: List<CommandArgumentDefinition<S>>,
        path: String,
    ): List<LiteralCommandNode<Source>> {
        val children = compileChildren(node, earlier, path)
        val command = commandOf(node)
        val requirement = requirementOf(node, path)

        return node.names.map { name ->
            val literal = GuardedLiteralNode(name, command, requirement, ::supersede)
            for (child in children) {
                literal.addChild(child)
            }
            literal
        }
    }

    private fun <T : Any> compileArgument(
        node: CommandNodeDefinition<S>,
        argument: CommandArgumentDefinition<S>,
        syntax: ArgumentSyntax<T>,
        earlier: List<CommandArgumentDefinition<S>>,
        path: String,
    ): CommandNode<Source> {
        val nativeType = syntax.createType()
        val requirement = requirementOf(node, path)
        val argumentNode = GuardedArgumentNode(
            name = node.names.single(),
            type = nativeType,
            isGreedy = syntax.isGreedy,
            command = commandOf(node),
            requirement = requirement,
            suggestions = suggestionsOf(node, argument, nativeType, earlier, requirement, path),
            supersede = ::supersede,
        )
        for (child in compileChildren(node, earlier + argument, path)) {
            argumentNode.addChild(child)
        }

        return argumentNode
    }

    /**
     * Returns the nodes for the children of [node], its raw nodes included.
     *
     * @param earlier the arguments of the path up to and including [node]
     */
    private fun compileChildren(
        node: CommandNodeDefinition<S>,
        earlier: List<CommandArgumentDefinition<S>>,
        path: String,
    ): List<CommandNode<Source>> {
        val children = ArrayList<CommandNode<Source>>()

        for (child in node.children) {
            val argument = child.argument
            val childPath = "$path ${segmentOf(child)}"

            if (argument == null) {
                children += compileLiterals(child, earlier, childPath)
            } else {
                children += compileArgument(
                    node = child,
                    argument = argument,
                    syntax = argument.type.syntax,
                    earlier = earlier,
                    path = childPath,
                )
            }
        }

        for (factory in node.rawNodes) {
            @Suppress("UNCHECKED_CAST")
            val raw = factory() as CommandNode<Source>
            if (children.any { sibling -> sibling.name == raw.name }) {
                throw CommandDefinitionException(
                    path = path,
                    problem = "'${raw.name}' is declared twice",
                    cause = null,
                )
            }

            children += raw
        }

        return children
    }

    /**
     * Returns what answers the suggestion requests of an argument node, or `null` if the
     * suggestions of its Brigadier type are all it offers and no requirement guards it.
     */
    private fun suggestionsOf(
        node: CommandNodeDefinition<S>,
        argument: CommandArgumentDefinition<S>,
        nativeType: ArgumentType<*>,
        earlier: List<CommandArgumentDefinition<S>>,
        requirement: NodeRequirement<Source>,
        path: String,
    ): SuggestionProvider<Source>? {
        val type = argument.type
        val isNativeOnly = type.suggestions.isNativeKept && type.suggestions.providers.isEmpty()
        val isGuarded = node.permissions.isNotEmpty() || node.requirements.isNotEmpty()
        if (isNativeOnly && !isGuarded) return null

        return SuggestionRunner(
            platform = platform,
            requests = requests,
            owner = owner,
            path = path,
            type = type,
            nativeType = nativeType,
            earlier = earlier,
            requirement = requirement,
        )
    }

    private fun supersede(source: Source, input: String) {
        requests.supersede(platform.requestKey(source), input)
    }

    private fun commandOf(node: CommandNodeDefinition<S>): Command<Source>? {
        val executor = node.executor ?: return null

        return platform.nodeCommand { context -> invoker.invoke(context, owner, executor) }
    }

    private fun requirementOf(
        node: CommandNodeDefinition<S>,
        path: String,
    ): NodeRequirement<Source> {
        return NodeRequirement(
            ownerName = owner.name,
            path = path,
            check = { source ->
                val sender = platform.senderOf(source)

                node.permissions.all { permission -> platform.hasPermission(sender, permission) } &&
                        node.requirements.all { requirement -> requirement(sender) }
            },
        )
    }

    private fun segmentOf(node: CommandNodeDefinition<S>): String {
        return pathSegment(node.names, node.argument)
    }
}
