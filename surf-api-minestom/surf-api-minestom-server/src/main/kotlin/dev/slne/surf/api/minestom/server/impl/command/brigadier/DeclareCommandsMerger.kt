package dev.slne.surf.api.minestom.server.impl.command.brigadier

import dev.slne.surf.api.minestom.command.CommandDefinition
import dev.slne.surf.api.minestom.command.argument.ArgumentDefinition
import dev.slne.surf.api.minestom.command.argument.ArgumentKind
import dev.slne.surf.api.minestom.server.impl.command.MinestomConditions
import it.unimi.dsi.fastutil.ints.IntArrayList
import it.unimi.dsi.fastutil.objects.ObjectArrayList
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

        val nodes = original.nodes().mapTo(ObjectArrayList()) { copyOf(it) }

        // The removed nodes stay in the array, unreachable from the root.
        val owned = registered.flatMapTo(HashSet()) { (labels, _) -> labels }
        val rootIndex = original.rootIndex()
        val root = nodes[rootIndex]
        val rootChildren = IntArrayList(
            root.children.filterNot { child -> nodes[child].isLiteral() && nodes[child].name in owned }
                .toIntArray()
        )
        roots.forEach { (labels, branches) ->
            labels.forEach { label -> rootChildren.add(emit(branches, nodes, label)) }
        }

        nodes[rootIndex] = copyOf(root, rootChildren.toIntArray())
        return DeclareCommandsPacket(nodes, rootIndex)
    }

    private fun DeclareCommandsPacket.Node.isLiteral(): Boolean =
        flags.toInt() and DeclareCommandsPacket.NODE_TYPE == DeclareCommandsPacket.TYPE_LITERAL

    private fun emit(
        source: PendingNode,
        nodes: MutableList<DeclareCommandsPacket.Node>,
        label: String? = source.literal,
    ): Int {
        val definition = source.definition
        val declaration = definition?.let(declarations::of)
        val suggestionsType = declaration?.suggestionsType
        val type = if (definition == null) DeclareCommandsPacket.TYPE_LITERAL else DeclareCommandsPacket.TYPE_ARGUMENT
        val executable = if (source.executable) DeclareCommandsPacket.IS_EXECUTABLE else 0
        val suggestions = if (suggestionsType != null) DeclareCommandsPacket.HAS_SUGGESTION_TYPE else 0
        val children = source.children.values.map { child -> emit(child, nodes) }.toIntArray()
        val index = nodes.size

        nodes += DeclareCommandsPacket.Node(
            (type or executable or suggestions).toByte(),
            children,
            0,
            definition?.nodeName ?: checkNotNull(label),
            declaration?.parser,
            declaration?.properties,
            suggestionsType.orEmpty(),
        )
        return index
    }

    private fun copyOf(source: DeclareCommandsPacket.Node, children: IntArray = source.children) =
        DeclareCommandsPacket.Node(
            source.flags,
            children,
            source.redirectedNode,
            source.name,
            source.parser,
            source.properties,
            source.suggestionsType,
        )

    /**
     * Folds the paths of [definition] that [sender] can use into one tree.
     *
     * Paths sharing a prefix share nodes, as Brigadier merges same-named children. A path is cut at
     * the first argument the sender may not use and contributes only the nodes up to its last
     * executable depth within the usable prefix. Returns `null` when the sender can execute no
     * path.
     */
    private fun treeFor(definition: CommandDefinition, sender: CommandSender): PendingNode? {
        val root = PendingNode(literal = null, definition = null)
        var any = false

        definition.paths.forEach { path ->
            if (!conditions.canUse(sender, path.permissions, path.requirements)) return@forEach

            val depths = path.executableDepths()
            val usable = path.arguments
                .indexOfFirst { argument ->
                    !conditions.canUse(sender, argument.permissions, argument.requirements)
                }
                .takeUnless { index -> index == -1 }
                ?: path.arguments.size
            val last = minOf(usable, depths.last)
            if (last < depths.first) return@forEach

            any = true
            var current = root
            if (0 in depths) root.executable = true

            for (index in 0 until last) {
                current = current.child(path.arguments[index])
                if (index + 1 in depths) current.executable = true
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
