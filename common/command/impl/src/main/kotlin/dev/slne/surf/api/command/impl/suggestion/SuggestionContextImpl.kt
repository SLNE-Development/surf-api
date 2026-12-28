package dev.slne.surf.api.command.impl.suggestion

import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import dev.slne.surf.api.command.CommandArgument
import dev.slne.surf.api.command.SuggestionContext
import dev.slne.surf.api.command.impl.CommandPlatform
import dev.slne.surf.api.command.impl.execution.ArgumentValues
import dev.slne.surf.api.command.impl.execution.ValuesContext
import dev.slne.surf.api.command.internal.CommandArgumentDefinition
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component

/**
 * The context of one request for the suggestions of an argument node.
 *
 * An earlier argument is resolved on its first read, after the ones before it, and parallel reads
 * share the result. [suggest] is thread-safe.
 *
 * @param brigadier the context that holds the earlier arguments
 * @param builder collects what the providers suggest
 * @param earlier the arguments before the one being suggested
 */
internal class SuggestionContextImpl<Source, S : Audience>(
    private val platform: CommandPlatform<Source, S>,
    brigadier: CommandContext<Source>,
    private val builder: SuggestionsBuilder,
    private val earlier: List<CommandArgumentDefinition<S>>,
) : SuggestionContext<S> {
    override val sender: S = platform.senderOf(brigadier.source)
    override val input: String get() = builder.remaining

    private val values = ArgumentValues(earlier, isExecutorReadable = false)
    private val resolutionContext = ValuesContext(platform, brigadier, sender, values)
    private val resolution = Mutex()

    override suspend fun <T> CommandArgument<T>.invoke(): T {
        val index = earlier.indexOfFirst { argument -> argument.handle === this }
        check(index >= 0) { "Argument $this does not precede the argument being suggested." }
        values.requireReadable(index)

        return resolution.withLock {
            values.resolve(resolutionContext, count = index + 1)
            values[this]
        }
    }

    @Synchronized
    override fun suggest(text: String, tooltip: Component?, offset: Int) {
        if (!text.startsWith(input.substring(offset), ignoreCase = true)) return

        val suggestion = builder.createOffset(builder.start + offset)
        if (tooltip == null) {
            suggestion.suggest(text)
        } else {
            suggestion.suggest(text, platform.toMessage(tooltip))
        }
        builder.add(suggestion)
    }

    /**
     * Returns what was suggested so far.
     */
    @Synchronized
    fun build(): Suggestions = builder.build()
}
