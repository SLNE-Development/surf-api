package dev.slne.surf.api.command.impl.execution

import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.tree.ArgumentCommandNode
import dev.slne.surf.api.command.ArgumentContext
import dev.slne.surf.api.command.CommandArgument
import dev.slne.surf.api.command.SurfCommandContext
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.internal.CommandArgumentDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component

/**
 * The argument values of one run or of one suggestion request.
 *
 * [resolve] fills them from left to right, and a value does not change afterwards. An argument that
 * failed is not resolved again: every later call of [resolve] that reaches it throws the same
 * failure. One whose resolution was cancelled is resolved anew. Calls of [resolve] must not
 * overlap.
 *
 * @param arguments the arguments of the command line in order, the omitted optional ones included
 * @param isExecutorReadable `false` for a suggestion request, which sees the source from before
 *   `/execute`; [resolve] then leaves out the arguments that need the executor
 */
internal class ArgumentValues<S : Audience>(
    private val arguments: List<CommandArgumentDefinition<S>>,
    private val isExecutorReadable: Boolean = true,
) {
    private val values = arrayOfNulls<Any>(arguments.size)
    private var resolvedCount = 0
    private var failure: Throwable? = null

    /**
     * Resolves the first [count] arguments: one that the line holds with its type, an omitted one
     * with its default. [context] reads the values resolved so far.
     *
     * A parser can resume even though its run was cancelled, so no argument follows then.
     */
    suspend fun resolve(context: SurfCommandContext<S>, count: Int = arguments.size) {
        val earlierFailure = failure
        if (earlierFailure != null && resolvedCount < count) throw earlierFailure

        while (resolvedCount < count) {
            currentCoroutineContext().ensureActive()
            val argument = arguments[resolvedCount]
            if (isReadable(argument)) {
                values[resolvedCount] = valueOrFailure(argument, context)
            }
            resolvedCount++
        }
    }

    /**
     * @throws IllegalStateException if [handle] is not on the path of the command line, is not
     *   resolved yet or needs an executor that cannot be read
     */
    @Suppress("UNCHECKED_CAST")
    operator fun <T> get(handle: CommandArgument<T>): T {
        val index = arguments.indexOfFirst { argument -> argument.handle === handle }
        check(index >= 0) { "Argument $handle is not on the path of this command line." }
        check(index < resolvedCount) { "Argument $handle is not resolved yet." }
        requireReadable(index)

        return values[index] as T
    }

    /**
     * Checks that the argument at [index] can be read.
     *
     * @throws IllegalStateException if it needs an executor that cannot be read
     */
    fun requireReadable(index: Int) {
        val argument = arguments[index]

        check(isReadable(argument)) {
            "Argument ${argument.handle} needs the executor and cannot be read in a " +
                    "suggestion provider."
        }
    }

    private fun isReadable(argument: CommandArgumentDefinition<S>): Boolean {
        return isExecutorReadable || !argument.type.syntax.needsExecutor
    }

    private suspend fun valueOrFailure(
        argument: CommandArgumentDefinition<S>,
        context: SurfCommandContext<S>,
    ): Any? {
        return try {
            valueOf(argument, context)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (thrown: Throwable) {
            failure = thrown
            throw thrown
        }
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

/**
 * The [SurfCommandContext] that reads its arguments from [values].
 */
internal class ValuesContext<Source, S : Audience>(
    private val platform: CommandPlatform<Source, S>,
    override val brigadier: CommandContext<Source>,
    override val sender: S,
    private val values: ArgumentValues<S>,
) : SurfCommandContext<S> {
    override val input: String get() = brigadier.input

    override fun hasPermission(permission: String): Boolean {
        return platform.hasPermission(sender, permission)
    }

    override fun sendReply(message: Component) {
        platform.reply(brigadier.source, message, toSender = null)
    }

    override fun sendReply(message: Component, toSender: () -> Component) {
        platform.reply(brigadier.source, message, toSender)
    }

    override fun <T> CommandArgument<T>.invoke(): T = values[this]
}

private class ResolvingContext<S : Audience>(
    run: SurfCommandContext<S>,
    override val name: String,
    override val argumentInput: String,
) : ArgumentContext<S>, SurfCommandContext<S> by run
