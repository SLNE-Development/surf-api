package dev.slne.surf.api.velocity.command.args

import com.google.common.reflect.TypeToken
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import com.velocitypowered.api.command.CommandSource
import dev.jorel.commandapi.CommandAPIHandler
import dev.jorel.commandapi.SuggestionInfo
import dev.jorel.commandapi.arguments.Argument
import dev.jorel.commandapi.arguments.ArgumentSuggestions
import dev.jorel.commandapi.arguments.CommandAPIArgumentType
import dev.jorel.commandapi.exceptions.WrapperCommandSyntaxException
import dev.jorel.commandapi.executors.CommandArguments
import kotlinx.coroutines.*
import kotlinx.coroutines.future.await
import kotlinx.coroutines.future.future
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import java.util.concurrent.CompletableFuture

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
 * [scope] therefore does not cancel a parse.
 *
 * @param T The final parsed argument type.
 * @param B The base argument type produced by the underlying [Argument].
 * @property base The underlying base argument used for initial parsing.
 * @property scope The [CoroutineScope] used to execute the suspendable parsing logic.
 */
abstract class SuspendCustomArgument<T, B>(
    private val base: Argument<B>,
    private val scope: CoroutineScope = defaultScope,
) : Argument<Deferred<T>>(
    base.nodeName,
    {
        base.rawType
    },
) {
    private val primitiveType by lazy { object : TypeToken<Deferred<T>>(javaClass) {} }

    override fun instance(): SuspendCustomArgument<T, B> = this

    @Suppress("UNCHECKED_CAST")
    override fun getPrimitiveType(): Class<Deferred<T>> {
        return primitiveType.rawType as Class<Deferred<T>>
    }

    /**
     * Suggests asynchronously from a suspending [suggest] function.
     *
     * Every request runs as a coroutine in [scope]. A source that sends a newer tab-complete
     * request, or disconnects, cancels its pending requests: see [SuggestionRequests]. Cancelling
     * the returned future cancels the coroutine, so [suggest] must stay cancellable.
     */
    protected abstract inner class SuspendArgumentSuggestions : ArgumentSuggestions<CommandSource> {
        @Throws(CommandSyntaxException::class)
        abstract suspend fun CoroutineScope.suggest(
            info: SuggestionInfo<CommandSource>,
            builder: SuggestionsBuilder,
        )

        final override fun suggest(
            info: SuggestionInfo<CommandSource>,
            builder: SuggestionsBuilder,
        ): CompletableFuture<Suggestions> {
            return launchSuggestions(this, info, builder) {
                suggest(info, builder)
                builder.build()
            }
        }
    }

    /**
     * Parses the argument asynchronously.
     *
     * This method is executed inside the provided [CoroutineScope] and may perform
     * suspendable or asynchronous operations such as database lookups or network calls.
     *
     * Implementations should throw [CommandSyntaxException] / [WrapperCommandSyntaxException] to
     * signal a user-facing parsing error.
     *
     * @param info Contextual information about the argument being parsed.
     * @return The parsed argument value.
     */
    @Throws(CommandSyntaxException::class, WrapperCommandSyntaxException::class)
    abstract suspend fun CoroutineScope.parse(info: CustomArgumentInfo<B>): T

    /**
     * Synchronously invoked by CommandAPI to parse the argument.
     *
     * Internally, this method returns a lazy [Deferred] that runs [parse] with the context of
     * [scope] on the first `await`.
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

        val parseScope = CoroutineScope(scope.coroutineContext + Job())

        return parseScope.async(start = CoroutineStart.LAZY) {
            val sender = cmdCtx.source as CommandSource
            val info = CustomArgumentInfo(sender, previousArgs, customResult, parsedInput)
            parse(info)
        }
    }

    override fun getArgumentType(): CommandAPIArgumentType = base.argumentType

    /**
     * Adapts [suggestions] to [ArgumentSuggestions]. The requests are bounded and cancelled like
     * those of [SuspendArgumentSuggestions].
     */
    protected fun stringCollectionSuspend(
        suggestions: suspend CoroutineScope.(SuggestionInfo<CommandSource>) -> Collection<String>,
    ): ArgumentSuggestions<CommandSource> {
        return object : ArgumentSuggestions<CommandSource> {
            override fun suggest(
                info: SuggestionInfo<CommandSource>,
                builder: SuggestionsBuilder,
            ): CompletableFuture<Suggestions> {
                return launchSuggestions(this, info, builder) {
                    val stringSuggestions = ArgumentSuggestions.strings<CommandSource>(
                        suggestions(info),
                    )

                    stringSuggestions.suggest(info, builder).await()
                }
            }
        }
    }

    private fun launchSuggestions(
        owner: Any,
        info: SuggestionInfo<CommandSource>,
        builder: SuggestionsBuilder,
        block: suspend CoroutineScope.() -> Suggestions,
    ): CompletableFuture<Suggestions> {
        val future = scope.future(block = block)
        SuggestionRequests.track(info.sender(), builder.input, owner, future)

        return future
    }

    /**
     * Input of [parse], with the meaning of CommandAPI's `CustomArgumentInfo`.
     *
     * @property sender the source running the command
     * @property previousArgs the arguments parsed before this one
     * @property input the raw text of this argument
     * @property currentInput the value the base argument parsed from [input]
     */
    class CustomArgumentInfo<B>(
        val sender: CommandSource,
        val previousArgs: CommandArguments,
        val input: String,
        val currentInput: B,
    )

    companion object {
        private val logger = ComponentLogger.logger()

        private val defaultScopeExceptionHandler = CoroutineExceptionHandler { _, t ->
            if (t is CancellationException) return@CoroutineExceptionHandler

            logger.atError()
                .setCause(t)
                .log("Uncaught exception in command parsing coroutine")
        }

        private val defaultScope = CoroutineScope(
            // We are not planning to do blocking work but preparing in case a developer messes up
            Dispatchers.IO.limitedParallelism(16)
                + SupervisorJob()
                + CoroutineName("Velocity Default Command Parsing Scope")
                + defaultScopeExceptionHandler,
        )
    }
}
