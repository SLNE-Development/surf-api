package dev.slne.surf.api.command.impl.suggestion

import com.google.common.flogger.LogPerBucketingStrategy
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.suggestion.SuggestionProvider
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.internal.CommandArgumentDefinition
import dev.slne.surf.api.common.util.logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import net.kyori.adventure.audience.Audience
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.function.Predicate

private val log = logger()

/**
 * Answers the suggestion requests of one argument node whose type has providers or leaves out the
 * suggestions of its Brigadier type, and of every node that has a requirement.
 *
 * It checks [requirement] itself: a platform can replace the node by a plain one that keeps this
 * provider, and not every Brigadier checks a requirement before it asks for suggestions.
 *
 * A request runs as a coroutine in the scope of the [owner] and reads the source that Brigadier
 * passes, which is the one from before `/execute`. Its future completes normally in every case,
 * because stock Brigadier never completes the merged result of siblings if one of them fails or is
 * cancelled. It has no entries if [requests] supersedes it, if the scope is cancelled, after a
 * command failure and after anything else that is thrown, which is logged at most once a minute
 * for each [path]. Cancelling the future cancels the coroutine.
 *
 * Any thread may use it.
 *
 * @param path the path of the node in its command, for messages
 * @param nativeType the Brigadier type of the node
 * @param earlier the arguments before the one of the node, which its providers can read
 * @param requirement the requirement of the node
 */
internal class SuggestionRunner<Source, S : Audience>(
    private val platform: CommandPlatform<Source, S>,
    private val requests: SuggestionRequests,
    private val owner: CommandOwner,
    private val path: String,
    private val type: CommandArgumentType<S, *>,
    private val nativeType: ArgumentType<*>,
    private val earlier: List<CommandArgumentDefinition<S>>,
    private val requirement: Predicate<Source>,
) : SuggestionProvider<Source> {
    override fun getSuggestions(
        context: CommandContext<Source>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        val requestKey = platform.requestKey(context.source)
        if (!requirement.test(context.source)) {
            requests.supersede(requestKey, builder.input)

            return Suggestions.empty()
        }

        val future = CompletableFuture<Suggestions>()
        requests.track(requestKey, input = builder.input, node = this, future = future)

        val native = askNativeType(context, builder)
        var suggestions = NO_SUGGESTIONS
        val job = owner.scope.launch { suggestions = collect(context, builder, native) }
        job.invokeOnCompletion { cancellation ->
            future.complete(if (cancellation == null) suggestions else NO_SUGGESTIONS)
        }
        future.whenComplete { _, _ -> job.cancel() }

        return future
    }

    /**
     * Asks the Brigadier type on the calling thread, as Brigadier does, if its suggestions are
     * offered as well.
     */
    private fun askNativeType(
        context: CommandContext<Source>,
        builder: SuggestionsBuilder,
    ): CompletableFuture<Suggestions> {
        if (!type.suggestions.isNativeKept) return Suggestions.empty()

        return try {
            nativeType.listSuggestions(context, builder.createOffset(builder.start))
        } catch (exception: Exception) {
            CompletableFuture.failedFuture(exception)
        }
    }

    private suspend fun collect(
        context: CommandContext<Source>,
        builder: SuggestionsBuilder,
        native: CompletableFuture<Suggestions>,
    ): Suggestions {
        return try {
            val request = SuggestionContextImpl(
                platform = platform,
                brigadier = contextAt(context, builder.start),
                builder = builder,
                earlier = earlier,
            )
            for (provider in type.suggestions.providers) {
                provider(request)
            }

            Suggestions.merge(builder.input, listOf(request.build(), native.await()))
        } catch (_: CommandSyntaxException) {
            NO_SUGGESTIONS
        } catch (cancellation: CancellationException) {
            currentCoroutineContext().ensureActive()
            logFailure(cancellation, builder.input)
            NO_SUGGESTIONS
        } catch (error: Throwable) {
            logFailure(error, builder.input)
            NO_SUGGESTIONS
        }
    }

    private fun logFailure(error: Throwable, line: String) {
        log.atWarning()
            .withCause(error)
            .per(path, LogPerBucketingStrategy.knownBounded())
            .atMostEvery(1, TimeUnit.MINUTES)
            .log("The suggestions of '%s' of %s failed for '%s'.", path, owner.name, line)
    }
}

/**
 * Returns the context in the redirect chain of [first] that holds the arguments before [cursor].
 * Brigadier passes the first context of the chain to a provider.
 */
private fun <Source> contextAt(first: CommandContext<Source>, cursor: Int): CommandContext<Source> {
    return generateSequence(first) { context -> context.child }
        .last { context -> context.range.start <= cursor }
}
