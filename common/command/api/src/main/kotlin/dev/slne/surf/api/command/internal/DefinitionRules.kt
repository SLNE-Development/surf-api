package dev.slne.surf.api.command.internal

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.tree.CommandNode
import dev.slne.surf.api.command.CommandDefinitionException
import net.kyori.adventure.audience.Audience

/**
 * A node of a command while the command is defined.
 *
 * The declaration that breaks a rule throws a [CommandDefinitionException] with its path. Only a
 * missing executor is found later, by [build].
 */
internal class NodeDraft<S : Audience>(
    private val parent: NodeDraft<S>?,
    private val names: List<String>,
    private val argument: CommandArgumentDefinition<S>?,
) {
    var description: String? = null

    private val permissions = ArrayList(argument?.type?.permissions.orEmpty())
    private val requirements = ArrayList<(S) -> Boolean>()
    private val children = ArrayList<NodeDraft<S>>()
    private val rawNodes = ArrayList<() -> CommandNode<*>>()
    private var executor: CommandExecutorDefinition<S>? = null

    val isRoot: Boolean get() = parent == null

    private val isOptional: Boolean get() = argument?.isOptional == true

    private val isGreedy: Boolean get() = argument?.type?.syntax?.isGreedy == true

    private val displayName: String
        get() = when {
            argument == null -> names.first()
            argument.isOptional -> "[${names.first()}]"
            else -> "<${names.first()}>"
        }

    fun arguments(): List<CommandArgumentDefinition<S>> {
        return line().mapNotNull { node -> node.argument }
    }

    fun addPermission(permission: String) {
        requireGuardable("permission")
        permissions += permission
    }

    fun addRequirement(requirement: (S) -> Boolean) {
        requireGuardable("requires")
        requirements += requirement
    }

    fun addChild(child: NodeDraft<S>) {
        if (isGreedy) {
            child.fail("nothing can follow the greedy argument ${argument?.handle}")
        }
        if (isOptional && !child.isOptional) {
            val optional = argument?.handle
            child.fail("only optional arguments can follow the optional argument $optional")
        }

        child.requireDistinctNames(siblingNames = children.flatMap { sibling -> sibling.names })
        if (child.argument != null) {
            requireUnambiguous(child, child.argument)
            requireWordChoices(child, child.argument)
        }
        children += child
    }

    fun addRawNode(factory: () -> CommandNode<*>) {
        if (isGreedy) {
            fail("a raw node cannot follow the greedy argument ${argument?.handle}")
        }
        if (isOptional) {
            fail("a raw node cannot follow the optional argument ${argument?.handle}")
        }

        rawNodes += factory
    }

    /**
     * Rejects a name that this node repeats or that [siblingNames] contains.
     *
     * Brigadier merges children of the same name and keeps the requirement of the first, so a
     * second one would run under the permissions of the first.
     */
    fun requireDistinctNames(siblingNames: List<String> = emptyList()) {
        val takenNames = HashSet(siblingNames)
        val duplicate = names.firstOrNull { name -> !takenNames.add(name) }
        if (duplicate != null) {
            fail("'$duplicate' is declared twice")
        }
    }

    /**
     * Makes [executor] run where the line ends: at this node and, as long as the node is an
     * optional argument, at the one before it.
     */
    fun bindExecutor(executor: CommandExecutorDefinition<S>) {
        for (node in line().asReversed()) {
            if (node.executor != null) node.fail("has more than one executor")
            node.executor = executor
            if (!node.isOptional) break
        }
    }

    fun build(): CommandNodeDefinition<S> {
        if (executor == null && children.isEmpty() && rawNodes.isEmpty()) {
            fail("has no executor")
        }

        return CommandNodeDefinition(
            names = names,
            argument = argument,
            permissions = permissions.toList(),
            requirements = requirements.toList(),
            children = children.map { child -> child.build() },
            rawNodes = rawNodes.toList(),
            executor = executor,
        )
    }

    fun fail(problem: String, cause: Throwable? = null): Nothing {
        val path = line().joinToString(separator = " ", prefix = "/") { node -> node.displayName }

        throw CommandDefinitionException(path = path, problem = problem, cause = cause)
    }

    private fun line(): List<NodeDraft<S>> {
        return generateSequence(this) { node -> node.parent }
            .toList()
            .asReversed()
    }

    private fun requireGuardable(guard: String) {
        if (isOptional) {
            fail("$guard would not cover the command without the optional argument")
        }
    }

    private fun requireUnambiguous(child: NodeDraft<S>, argument: CommandArgumentDefinition<S>) {
        if (arguments().any { earlier -> earlier.handle.name == argument.handle.name }) {
            child.fail("two arguments of the path have the same name")
        }

        val twin = children
            .mapNotNull { sibling -> sibling.argument }
            .firstOrNull { sibling -> sibling.type.syntax.key == argument.type.syntax.key }
        if (twin != null) {
            child.fail("cannot be told apart from ${twin.handle} beside it")
        }
    }

    private fun requireWordChoices(child: NodeDraft<S>, argument: CommandArgumentDefinition<S>) {
        val phrase = argument.type.choices.firstOrNull { choice -> !isWord(choice) }
        if (phrase != null) {
            child.fail("'$phrase' is not a word; declare it with literal")
        }
    }

    private fun isWord(text: String): Boolean {
        return text.isNotEmpty() && text.all(StringReader::isAllowedInUnquotedString)
    }
}
