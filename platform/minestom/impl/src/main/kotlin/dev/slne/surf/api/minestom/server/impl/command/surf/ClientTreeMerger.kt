package dev.slne.surf.api.minestom.server.impl.command.surf

import com.mojang.brigadier.arguments.*
import com.mojang.brigadier.tree.ArgumentCommandNode
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.minestom.command.MinestomCommandSource
import dev.slne.surf.api.minestom.server.impl.command.brigadier.declareCommandsNode
import dev.slne.surf.api.minestom.server.impl.command.brigadier.flagsOf
import dev.slne.surf.api.minestom.server.impl.command.brigadier.withChildren
import net.minestom.server.command.builder.arguments.Argument
import net.minestom.server.command.builder.arguments.ArgumentType
import net.minestom.server.command.builder.arguments.minecraft.SuggestionType
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket

/**
 * Appends the commands of the DSL to the [DeclareCommandsPacket] of a player.
 *
 * A node that the source may not use is left out with its subtree. An argument of a Brigadier type
 * is declared with the vanilla parser of that type, and any other one as a greedy string. An
 * argument with suggestions of its own asks the server for them. Redirects are not declared.
 */
internal object ClientTreeMerger {

    /**
     * Returns [original], which is not modified, with a root child for each of [commands] that
     * [source] may use.
     */
    fun merge(
        original: DeclareCommandsPacket,
        commands: Collection<CommandNode<MinestomCommandSource>>,
        source: MinestomCommandSource,
    ): DeclareCommandsPacket {
        val visible = commands.filter { command -> command.canUse(source) }
        if (visible.isEmpty()) return original

        val nodes = original.nodes().toMutableList<DeclareCommandsPacket.Node?>()
        val added = visible.map { command -> append(command, source, nodes) }
        val rootIndex = original.rootIndex()
        val root = original.nodes()[rootIndex]
        nodes[rootIndex] = root.withChildren(root.children() + added.toIntArray())

        return DeclareCommandsPacket(nodes.requireNoNulls(), rootIndex)
    }

    /**
     * Appends [node] and its subtree to [nodes] and returns the index of [node].
     */
    private fun append(
        node: CommandNode<MinestomCommandSource>,
        source: MinestomCommandSource,
        nodes: MutableList<DeclareCommandsPacket.Node?>,
    ): Int {
        val index = nodes.size
        nodes.add(null)

        val children = node.children
            .filter { child -> child.canUse(source) }
            .map { child -> append(child, source, nodes) }
            .toIntArray()

        nodes[index] = if (node is ArgumentCommandNode<*, *>) {
            argumentOf(node, children)
        } else {
            declareCommandsNode(
                flags = flagsOf(
                    type = DeclareCommandsPacket.TYPE_LITERAL,
                    executable = node.command != null,
                ),
                children = children,
                name = node.name,
            )
        }

        return index
    }

    private fun argumentOf(
        node: ArgumentCommandNode<*, *>,
        children: IntArray,
    ): DeclareCommandsPacket.Node {
        val vanilla = vanillaArgumentOf(node)
        val argument = vanilla ?: ArgumentType.StringArray(node.name)
        val asksServer = vanilla == null || node.customSuggestions != null

        return declareCommandsNode(
            flags = flagsOf(
                type = DeclareCommandsPacket.TYPE_ARGUMENT,
                executable = node.command != null,
                hasSuggestionsType = asksServer,
            ),
            children = children,
            name = node.name,
            parser = argument.parser(),
            properties = argument.nodeProperties(),
            suggestionsType = if (asksServer) SuggestionType.ASK_SERVER.identifier else "",
        )
    }

    /**
     * Returns the Minestom argument that the client parses like [node], or `null` if its type is
     * none of Brigadier's.
     */
    private fun vanillaArgumentOf(node: ArgumentCommandNode<*, *>): Argument<*>? {
        val name = node.name

        return when (val type = node.type) {
            is BoolArgumentType -> ArgumentType.Boolean(name)
            is IntegerArgumentType -> ArgumentType.Integer(name)
                .min(type.minimum)
                .max(type.maximum)

            is LongArgumentType -> ArgumentType.Long(name).min(type.minimum).max(type.maximum)
            is FloatArgumentType -> ArgumentType.Float(name).min(type.minimum).max(type.maximum)
            is DoubleArgumentType -> ArgumentType.Double(name).min(type.minimum).max(type.maximum)
            is StringArgumentType -> when (type.type!!) {
                StringArgumentType.StringType.SINGLE_WORD -> ArgumentType.Word(name)
                StringArgumentType.StringType.QUOTABLE_PHRASE -> ArgumentType.String(name)
                StringArgumentType.StringType.GREEDY_PHRASE -> ArgumentType.StringArray(name)
            }

            else -> null
        }
    }
}
