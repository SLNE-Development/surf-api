package dev.slne.surf.api.minestom.command.dsl

import dev.slne.surf.api.minestom.command.argument.Argument
import dev.slne.surf.api.minestom.command.suggestion.*

fun <T> Argument<T>.replaceSuggestions(vararg values: String): Argument<T> {
    return replaceSuggestions(ArgumentSuggestions.strings(*values))
}

fun <T> Argument<T>.includeSuggestions(vararg values: String): Argument<T> {
    return includeSuggestions(ArgumentSuggestions.strings(*values))
}

fun <T> Argument<T>.replaceSuggestionsAsync(
    provider: suspend (SuggestionInfo) -> Collection<String>,
): Argument<T> = replaceSuggestions(ArgumentSuggestions.stringsAsync(provider))

fun <T> Argument<T>.includeSuggestionsAsync(
    provider: suspend (SuggestionInfo) -> Collection<String>,
): Argument<T> = includeSuggestions(ArgumentSuggestions.stringsAsync(provider))

fun <T> Argument<T>.replaceSuggestionsWithTooltips(vararg values: StringTooltip): Argument<T> {
    return replaceSuggestions(ArgumentSuggestions.stringsWithTooltips(*values))
}

fun <T> Argument<T>.replaceSuggestionsWithTooltips(
    provider: (SuggestionInfo) -> Collection<StringTooltip>,
): Argument<T> = replaceSuggestions(ArgumentSuggestions.stringsWithTooltips(provider))

fun <T> Argument<T>.includeSuggestionsWithTooltips(vararg values: StringTooltip): Argument<T> {
    return includeSuggestions(ArgumentSuggestions.stringsWithTooltips(*values))
}

fun <T> Argument<T>.includeSuggestionsWithTooltips(
    provider: (SuggestionInfo) -> Collection<StringTooltip>,
): Argument<T> = includeSuggestions(ArgumentSuggestions.stringsWithTooltips(provider))

fun <T> Argument<T>.replaceSuggestionsWithTooltipsAsync(
    provider: suspend (SuggestionInfo) -> Collection<StringTooltip>,
): Argument<T> = replaceSuggestions(ArgumentSuggestions.stringsWithTooltipsAsync(provider))

fun <T> Argument<T>.includeSuggestionsWithTooltipsAsync(
    provider: suspend (SuggestionInfo) -> Collection<StringTooltip>,
): Argument<T> = includeSuggestions(ArgumentSuggestions.stringsWithTooltipsAsync(provider))

fun <T> Argument<T>.replaceSafeSuggestions(vararg values: T): Argument<T> {
    return replaceSafeSuggestions(SafeSuggestions.suggest(*values))
}

fun <T> Argument<T>.includeSafeSuggestions(vararg values: T): Argument<T> {
    return includeSafeSuggestions(SafeSuggestions.suggest(*values))
}

fun <T> Argument<T>.replaceSafeSuggestionsAsync(
    provider: suspend (SuggestionInfo) -> Collection<T>,
): Argument<T> = replaceSafeSuggestions(SafeSuggestions.suggestAsync(provider))

fun <T> Argument<T>.includeSafeSuggestionsAsync(
    provider: suspend (SuggestionInfo) -> Collection<T>,
): Argument<T> = includeSafeSuggestions(SafeSuggestions.suggestAsync(provider))

fun <T> Argument<T>.replaceSafeSuggestionsWithTooltips(vararg values: Tooltip<T>): Argument<T> {
    return replaceSafeSuggestions(SafeSuggestions.tooltips(*values))
}

fun <T> Argument<T>.replaceSafeSuggestionsWithTooltips(
    provider: (SuggestionInfo) -> Collection<Tooltip<T>>,
): Argument<T> = replaceSafeSuggestions(SafeSuggestions.tooltips(provider))

fun <T> Argument<T>.includeSafeSuggestionsWithTooltips(vararg values: Tooltip<T>): Argument<T> {
    return includeSafeSuggestions(SafeSuggestions.tooltips(*values))
}

fun <T> Argument<T>.includeSafeSuggestionsWithTooltips(
    provider: (SuggestionInfo) -> Collection<Tooltip<T>>,
): Argument<T> = includeSafeSuggestions(SafeSuggestions.tooltips(provider))

fun <T> Argument<T>.replaceSafeSuggestionsWithTooltipsAsync(
    provider: suspend (SuggestionInfo) -> Collection<Tooltip<T>>,
): Argument<T> = replaceSafeSuggestions(SafeSuggestions.tooltipsAsync(provider))

fun <T> Argument<T>.includeSafeSuggestionsWithTooltipsAsync(
    provider: suspend (SuggestionInfo) -> Collection<Tooltip<T>>,
): Argument<T> = includeSafeSuggestions(SafeSuggestions.tooltipsAsync(provider))

fun <T> Argument<T>.replaceSuggestions(branch: SuggestionsBranch): Argument<T> {
    return replaceSuggestions(ArgumentSuggestions.branch(branch))
}

fun <T> Argument<T>.includeSuggestions(branch: SuggestionsBranch): Argument<T> {
    return includeSuggestions(ArgumentSuggestions.branch(branch))
}
