package dev.slne.surf.api.paper.command.args

import com.mojang.brigadier.context.CommandContext
import dev.jorel.commandapi.CommandAPIBukkit
import dev.jorel.commandapi.CommandAPIHandler
import dev.jorel.commandapi.arguments.Argument
import dev.jorel.commandapi.arguments.CustomArgument
import dev.jorel.commandapi.executors.CommandArguments
import dev.slne.surf.api.paper.command.executors.callingPluginCommandScope
import kotlinx.coroutines.*

/**
 * Base class for custom CommandAPI arguments whose parsing logic is executed asynchronously
 * using Kotlin coroutines.
 *
 * This abstraction allows implementing suspendable parsing logic while still integrating
 * with CommandAPI's synchronous argument parsing pipeline by returning a [Deferred].
 *
 * CommandAPI parses the earlier arguments of a tab-completion request too, so the parser starts on
 * the first `await` of the [Deferred], and a command line that is never executed runs no parser.
 * The coroutine runs with the context of [scope] but under a job of its own: an unstarted
 * coroutine never completes, so as a child of [scope] it would stay registered there. Cancelling
 * the plugin scope or [scope] therefore does not cancel a parse.
 *
 * @param T The final parsed argument type.
 * @param B The base argument type produced by the underlying [Argument].
 * @property base The underlying base argument used for initial parsing.
 * @param scope The [CoroutineScope] that runs the parsing logic; `null` for the scope of the plugin
 * that declares the argument, on the server thread.
 */
abstract class SuspendCustomArgument<T, B>(
    private val base: Argument<B>,
    scope: CoroutineScope? = null,
) : CustomArgument<Deferred<T>, B>(
    base,
    { _ ->
        throw UnsupportedOperationException(
            "Parsing is performed asynchronously via the overridden parse method",
        )
    },
) {

    private val scope: () -> CoroutineScope = if (scope != null) {
        { scope }
    } else {
        callingPluginCommandScope()
    }

    /**
     * Parses the argument asynchronously.
     *
     * This method is executed inside the provided [CoroutineScope] and may perform
     * suspendable or asynchronous operations such as database lookups or network calls.
     *
     * Implementations should throw [CustomArgumentException] to signal a user-facing
     * parsing error.
     *
     * @param info Contextual information about the argument being parsed.
     * @return The parsed argument value.
     * @throws CustomArgumentException If parsing fails with a user-facing error.
     */
    @Throws(CustomArgumentException::class)
    abstract suspend fun CoroutineScope.parse(info: CustomArgumentInfo<B>): T

    /**
     * Synchronously invoked by CommandAPI to parse the argument.
     *
     * Internally, this method returns a lazy [Deferred] that runs [parse] with the context of
     * [scope] on the first `await`.
     *
     * Any thrown [CustomArgumentException] is converted into a Brigadier
     * [com.mojang.brigadier.exceptions.CommandSyntaxException].
     *
     * @param cmdCtx The Brigadier command context.
     * @param key The argument node name.
     * @param previousArgs Previously parsed command arguments.
     * @return A [Deferred] that completes with the parsed argument value once awaited.
     */
    final override fun <CommandSourceStack : Any> parseArgument(
        cmdCtx: CommandContext<CommandSourceStack>,
        key: String,
        previousArgs: CommandArguments,
    ): Deferred<T> {
        val customResult = CommandAPIHandler.getRawArgumentInput(cmdCtx, key)
        val parsedInput = base.parseArgument(cmdCtx, key, previousArgs)

        val parseScope = CoroutineScope(scope().coroutineContext + Job())

        return parseScope.async(start = CoroutineStart.LAZY) {
            try {
                val sender = CommandAPIBukkit.get<CommandSourceStack>()
                    .getCommandSenderFromCommandSource(cmdCtx.source).source
                val info = CustomArgumentInfo(sender, previousArgs, customResult, parsedInput)
                parse(info)
            } catch (e: CustomArgumentException) {
                throw e.toCommandSyntax(customResult, cmdCtx)
            }
        }
    }
}
