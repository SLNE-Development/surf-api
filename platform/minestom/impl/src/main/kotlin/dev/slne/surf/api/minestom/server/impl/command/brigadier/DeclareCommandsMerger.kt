package dev.slne.surf.api.minestom.server.impl.command.brigadier

import dev.slne.surf.api.minestom.command.CommandDefinition
import dev.slne.surf.api.minestom.command.argument.ArgumentDefinition
import dev.slne.surf.api.minestom.command.argument.ArgumentKind
import dev.slne.surf.api.minestom.server.impl.command.MinestomConditions
import net.minestom.server.command.ArgumentParserType
import net.minestom.server.command.CommandSender
import net.minestom.server.network.packet.server.play.DeclareCommandsPacket

/**
 * Merges the CommandAPI's commands into the [DeclareCommandsPacket] Minestom builds for a player.
 *
 * Paths and arguments the sender fails the permissions or requirements of are omitted, and a
 * command with no usable path is not declared at all. Holds no per-call state; safe to call from
 * any thread.
 */
internal class DeclareCommandsMerger(
    private val tree: BrigadierCommandTree,
    private val conditions: MinestomConditions = MinestomConditions(),
    private val declarations: NodeDeclarations = NodeDeclarations(),
) {
    /**
     * Returns a packet with a root literal for every label of every command [sender] can use,
     * appended to the nodes of [original].
     *
     * [original] is not modified and is returned as is when no command is registered. A root
     * literal of [original] that carries a CommandAPI label is removed so the merged tree is the
     * only declaration of that label.
     */
    fun merge(original: DeclareCommandsPacket, sender: CommandSender): DeclareCommandsPacket {
        val registered = tree.registered()
        if (registered.isEmpty()) return original

        val roots = registered.mapNotNull { (labels, definition) ->
            treeFor(definition, sender)?.let { branches -> labels to branches }
        }

        val nodes = original.nodes().toMutableList<DeclareCommandsPacket.Node?>()
        val extraRootChildren = mutableListOf<Int>()

        for ((labels, branches) in roots) {
            for (label in labels) {
                extraRootChildren += emit(label, branches, nodes)
            }
        }

        // The removed nodes stay in the array, unreachable from the root.
        val owned = registered.flatMapTo(HashSet()) { (labels, _) -> labels }
        val originalNodes = original.nodes()
        val originalRoot = originalNodes[original.rootIndex()]
        val keptRootChildren = originalRoot.children()
            .filterNot { child ->
                val node = originalNodes[child]
                node.isLiteral() && node.name() in owned
            }
        nodes[original.rootIndex()] = originalRoot.withChildren(
            (keptRootChildren + extraRootChildren).toIntArray(),
        )

        return DeclareCommandsPacket(nodes.requireNoNulls(), original.rootIndex())
    }

    private fun DeclareCommandsPacket.Node.isLiteral(): Boolean {
        val type = flags().toInt() and DeclareCommandsPacket.NODE_TYPE
        return type == DeclareCommandsPacket.TYPE_LITERAL
    }

    private fun DeclareCommandsPacket.Node.withChildren(
        children: IntArray,
    ): DeclareCommandsPacket.Node {
        return declareCommandsNode(
            flags = flags(),
            children = children,
            name = name(),
            parser = parser(),
            properties = properties(),
            suggestionsType = suggestionsType(),
            redirectedNode = redirectedNode(),
        )
    }

    /**
     * Appends [source] and its subtree to [nodes] in pre-order and returns the index of [source].
     *
     * A parent's index is always lower than the indices of its children.
     */
    private fun emit(
        label: String?,
        source: PendingNode,
        nodes: MutableList<DeclareCommandsPacket.Node?>,
    ): Int {
        val index = nodes.size
        nodes += null

        val children = source.children.values
            .map { child -> emit(child.literal, child, nodes) }
            .toIntArray()
        nodes[index] = nodeOf(label, source, children)

        return index
    }

    private fun nodeOf(
        label: String?,
        source: PendingNode,
        children: IntArray,
    ): DeclareCommandsPacket.Node {
        val definition = source.definition
        if (definition == null) {
            return declareCommandsNode(
                flags = flagsOf(DeclareCommandsPacket.TYPE_LITERAL, source.executable),
                children = children,
                name = checkNotNull(label),
            )
        }

        val declaration = declarations.of(definition)
        val suggestionsType = declaration.suggestionsType

        return declareCommandsNode(
            flags = flagsOf(
                DeclareCommandsPacket.TYPE_ARGUMENT,
                source.executable,
                suggestionsType != null,
            ),
            children = children,
            name = definition.nodeName,
            parser = declaration.parser,
            properties = declaration.properties,
            suggestionsType = suggestionsType ?: "",
        )
    }

    /**
     * The flags of a node: its type, its executable bit and whether it carries a suggestions type.
     * The packet writes a suggestions type only when its flag is set.
     */
    private fun flagsOf(
        type: Int,
        executable: Boolean,
        hasSuggestionsType: Boolean = false,
    ): Byte {
        var flags = type
        if (executable) {
            flags = flags or DeclareCommandsPacket.IS_EXECUTABLE
        }
        if (hasSuggestionsType) {
            flags = flags or DeclareCommandsPacket.HAS_SUGGESTION_TYPE
        }

        return flags.toByte()
    }

    /**
     * Folds the paths of [definition] that [sender] can use into one tree.
     *
     * Paths sharing a prefix share nodes, as Brigadier merges same-named children. A path is cut at
     * the first argument the sender may not use and contributes only the nodes up to its last
     * executable depth within the usable prefix.
     *
     * @return the merged tree, or `null` when the sender can execute no path.
     */
    private fun treeFor(definition: CommandDefinition, sender: CommandSender): PendingNode? {
        val root = PendingNode(literal = null, definition = null)
        var any = false

        for (path in definition.paths) {
            if (!conditions.canUse(sender, path.permissions, path.requirements)) continue

            val depths = path.executableDepths()
            val usable = path.arguments
                .indexOfFirst { argument ->
                    !conditions.canUse(sender, argument.permissions, argument.requirements)
                }
                .takeUnless { index -> index == -1 }
                ?: path.arguments.size
            val last = minOf(usable, depths.last)
            if (last < depths.first) continue

            any = true
            var current = root

            if (0 in depths) {
                root.executable = true
            }

            for (index in 0 until last) {
                current = current.child(path.arguments[index])

                if (index + 1 in depths) {
                    current.executable = true
                }
            }
        }

        return root.takeIf { any }
    }

    private class PendingNode(val literal: String?, val definition: ArgumentDefinition<*>?) {
        var executable = false
        val children = LinkedHashMap<String, PendingNode>()

        fun child(argument: ArgumentDefinition<*>): PendingNode {
            val kind = argument.kind
            val literal = (kind as? ArgumentKind.Literal)?.literal
            val key = if (literal != null) "literal:$literal" else "argument:${argument.nodeName}"

            return children.getOrPut(key) {
                PendingNode(
                    literal = literal,
                    definition = if (literal == null) argument else null,
                )
            }
        }
    }
}

/**
 * Creates a [DeclareCommandsPacket.Node] with the defaults of a node that has no redirect, parser
 * or suggestions type.
 */
internal fun declareCommandsNode(
    flags: Byte,
    children: IntArray,
    name: String = "",
    parser: ArgumentParserType? = null,
    properties: ByteArray? = null,
    suggestionsType: String = "",
    redirectedNode: Int = 0,
): DeclareCommandsPacket.Node {
    return DeclareCommandsPacket.Node(
        flags,
        children,
        redirectedNode,
        name,
        parser,
        properties,
        suggestionsType,
    )
}
