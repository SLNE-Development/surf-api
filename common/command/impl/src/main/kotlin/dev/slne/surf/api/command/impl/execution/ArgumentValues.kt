package dev.slne.surf.api.command.impl.execution

import com.mojang.brigadier.tree.ArgumentCommandNode
import dev.slne.surf.api.command.ArgumentContext
import dev.slne.surf.api.command.CommandArgument
import dev.slne.surf.api.command.SurfCommandContext
import dev.slne.surf.api.command.internal.CommandArgumentDefinition
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.kyori.adventure.audience.Audience

/**
 * The argument values of one run.
 *
 * [resolve] fills them in the coroutine of the run before the executor starts, and they do not
 * change afterwards.
 *
 * @param arguments the arguments of the command line in order, the omitted optional ones included
 */
internal class ArgumentValues<S : Audience>(
    private val arguments: List<CommandArgumentDefinition<S>>,
) {
    private val values = arrayOfNulls<Any>(arguments.size)
    private var resolvedCount = 0

    /**
     * Resolves the arguments from left to right: one that the line holds with its type, an omitted
     * one with its default. [context] reads the values resolved so far.
     *
     * A parser can resume even though its run was cancelled, so no argument follows then.
     */
    suspend fun resolve(context: SurfCommandContext<S>) {
        for ((index, argument) in arguments.withIndex()) {
            currentCoroutineContext().ensureActive()
            values[index] = valueOf(argument, context)
            resolvedCount = index + 1
        }
    }

    /**
     * @throws IllegalStateException if [handle] is not on the path of the command line or is not
     *   resolved yet
     */
    @Suppress("UNCHECKED_CAST")
    operator fun <T> get(handle: CommandArgument<T>): T {
        val index = arguments.indexOfFirst { argument -> argument.handle === handle }
        check(index >= 0) { "Argument $handle is not on the path of this command line." }
        check(index < resolvedCount) { "Argument $handle is not resolved yet." }

        return values[index] as T
    }

    private suspend fun valueOf(
        argument: CommandArgumentDefinition<S>,
        context: SurfCommandContext<S>,
    ): Any? {
        val name = argument.handle.name
        val brigadier = context.brigadier
        val parsedNode = brigadier.nodes.firstOrNull { parsed ->
            parsed.node is ArgumentCommandNode<*, *> && parsed.node.name == name
        }

        if (parsedNode == null) {
            val default = checkNotNull(argument.default) {
                "Argument ${argument.handle} is missing in the command line."
            }

            return default(context)
        }

        val argumentContext = ResolvingContext(
            run = context,
            name = name,
            argumentInput = parsedNode.range.get(context.input),
        )

        return argument.type.resolve(argumentContext, brigadier.getArgument(name, Any::class.java))
    }
}

private class ResolvingContext<S : Audience>(
    run: SurfCommandContext<S>,
    override val name: String,
    override val argumentInput: String,
) : ArgumentContext<S>, SurfCommandContext<S> by run
