package dev.slne.surf.api.command

import com.mojang.brigadier.arguments.ArgumentType
import dev.slne.surf.api.command.internal.ArgumentSyntax
import dev.slne.surf.api.command.internal.TypeSuggestions
import dev.slne.surf.api.messages.Colors
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component

/**
 * Describes how a command reads one argument: the Brigadier type that the client and the parser
 * see, the conversion into [T], the suggestions and the permissions.
 *
 * Instances are immutable and can be shared between commands and threads. [map], [parse], [filter],
 * [requiresPermission] and the suggestion functions return a new type. It keeps the Brigadier type,
 * its greediness, its need for the executor and its permissions. [map], [parse], [filter] and
 * [requiresPermission] keep the suggestions as well. A type built from a suspending one suspends
 * too, and [parse] always returns a suspending type. [nativeArgument] creates the first type of
 * such a chain.
 *
 * @param S the sender type the argument needs; [Audience] for one that works on every platform
 * @param T the type of the value
 */
class CommandArgumentType<in S : Audience, T> internal constructor(
    @property:InternalSurfApi val syntax: ArgumentSyntax<*>,
    @property:InternalSurfApi val isSuspending: Boolean,
    @property:InternalSurfApi val permissions: List<String>,
    @property:InternalSurfApi val suggestions: TypeSuggestions<S>,
    @property:InternalSurfApi val format: ((T) -> String)?,
    @property:InternalSurfApi val resolve: suspend ArgumentContext<S>.(Any) -> T,
    internal val choices: List<String>,
)

/**
 * Returns a type that reads its value with the Brigadier type that [type] creates.
 *
 * ```kotlin
 * fun angle(): CommandArgumentType<Audience, Float> {
 *     return nativeArgument("brigadier:float") { FloatArgumentType.floatArg(-180f, 180f) }
 * }
 * ```
 *
 * The type may be parsed without the command source, for example when another argument type reads
 * several values with it, so `ArgumentType.parse(reader, source)` is not always called. Check
 * permissions and resolve against the source in [map] or [parse].
 *
 * @param key identifies the parser; types that the command line cannot tell apart share a key, and
 *   two sibling arguments with the same key are a definition error
 * @param isGreedy whether the argument reads the rest of the line
 * @param needsExecutor whether the value can only be read against the executor, so that a
 *   suggestion provider cannot read it
 * @param type creates the Brigadier type; called whenever the nodes of a command are built
 */
fun <T : Any> nativeArgument(
    key: String,
    isGreedy: Boolean = false,
    needsExecutor: Boolean = false,
    type: () -> ArgumentType<T>,
): CommandArgumentType<Audience, T> {
    return CommandArgumentType(
        syntax = ArgumentSyntax(
            key = key,
            isGreedy = isGreedy,
            needsExecutor = needsExecutor,
            createType = type,
        ),
        isSuspending = false,
        permissions = emptyList(),
        suggestions = TypeSuggestions(isNativeKept = true, providers = emptyList()),
        format = null,
        resolve = { parsed ->
            @Suppress("UNCHECKED_CAST")
            parsed as T
        },
        choices = emptyList(),
    )
}

/**
 * Returns a type whose value [mapper] converts.
 *
 * [mapper] runs when the command runs, and also when a suggestion provider of a later argument
 * reads this argument. Typing the argument itself does not run it. It may [fail] and cannot
 * suspend; [parse] can.
 *
 * @param format converts a value back into the text that a player types, for [suggestsValues]
 */
fun <S : Audience, B, T> CommandArgumentType<S, B>.map(
    format: ((T) -> String)? = null,
    mapper: ArgumentContext<S>.(B) -> T,
): CommandArgumentType<S, T> {
    val base = this

    return convertedTo(
        format = format,
        isSuspending = isSuspending,
        resolve = { parsed -> mapper(base.resolve(this, parsed)) },
    )
}

/**
 * Returns a type whose value the suspending [parser] converts.
 *
 * [parser] runs when the command runs, and also when a suggestion provider of a later argument
 * reads this argument. Typing the argument itself does not run it. It may [fail].
 *
 * @param format converts a value back into the text that a player types, for [suggestsValues]
 */
fun <S : Audience, B, T> CommandArgumentType<S, B>.parse(
    format: ((T) -> String)? = null,
    parser: suspend ArgumentContext<S>.(B) -> T,
): CommandArgumentType<S, T> {
    val base = this

    return convertedTo(
        format = format,
        isSuspending = true,
        resolve = { parsed -> parser(base.resolve(this, parsed)) },
    )
}

/**
 * Returns a type that fails the command for a value that [predicate] rejects.
 *
 * The failure repeats the typed input in the language of the client. A [predicate] that calls
 * [fail] itself replaces that message.
 */
fun <S : Audience, T> CommandArgumentType<S, T>.filter(
    predicate: ArgumentContext<S>.(T) -> Boolean,
): CommandArgumentType<S, T> {
    val base = this

    return convertedTo(
        format = format,
        isSuspending = isSuspending,
        resolve = { parsed ->
            val value = base.resolve(this, parsed)

            if (!predicate(value)) {
                fail {
                    append(
                        Component.translatable(
                            "argument.enum.invalid",
                            Colors.ERROR,
                            Component.text(argumentInput, Colors.VARIABLE_VALUE),
                        ),
                    )
                }
            }

            value
        },
    )
}

/**
 * Returns a type that suggests the texts of [provider] instead of what this type suggests.
 */
fun <S : Audience, T> CommandArgumentType<S, T>.suggests(
    provider: suspend SuggestionContext<S>.() -> Iterable<String>,
): CommandArgumentType<S, T> {
    return suggestsWith {
        for (text in provider()) {
            suggest(text)
        }
    }
}

/**
 * Returns a type that suggests the values of [provider] instead of what this type suggests.
 *
 * The `format` given to [map] or [parse] converts each value into its text.
 *
 * @throws IllegalStateException if this type has no format
 */
fun <S : Audience, T> CommandArgumentType<S, T>.suggestsValues(
    provider: suspend SuggestionContext<S>.() -> Iterable<T>,
): CommandArgumentType<S, T> {
    val format = checkNotNull(format) { "Suggesting values needs a type with a format." }

    return suggestsWith {
        for (value in provider()) {
            suggest(format(value))
        }
    }
}

/**
 * Returns a type whose suggestions [provider] makes, instead of what this type suggests.
 *
 * [provider] calls [SuggestionContext.suggest], which also takes a tooltip and an offset.
 */
fun <S : Audience, T> CommandArgumentType<S, T>.suggestsWith(
    provider: suspend SuggestionContext<S>.() -> Unit,
): CommandArgumentType<S, T> {
    return withSuggestions(TypeSuggestions(isNativeKept = false, providers = listOf(provider)))
}

/**
 * Returns a type that suggests what [provider] adds to the suggestions of this type.
 */
fun <S : Audience, T> CommandArgumentType<S, T>.alsoSuggests(
    provider: suspend SuggestionContext<S>.() -> Unit,
): CommandArgumentType<S, T> {
    return withSuggestions(
        TypeSuggestions(
            isNativeKept = suggestions.isNativeKept,
            providers = suggestions.providers + provider,
        ),
    )
}

/**
 * Returns a type that only a sender with [permission] can use, in addition to the permissions that
 * this type already requires.
 */
fun <S : Audience, T> CommandArgumentType<S, T>.requiresPermission(
    permission: String,
): CommandArgumentType<S, T> {
    return CommandArgumentType(
        syntax = syntax,
        isSuspending = isSuspending,
        permissions = permissions + permission,
        suggestions = suggestions,
        format = format,
        resolve = resolve,
        choices = choices,
    )
}

/**
 * Returns a type that declares [choices] as the only words it accepts. Its parser has to enforce
 * that; a command definition rejects a choice that is not a word.
 */
internal fun <S : Audience, T> CommandArgumentType<S, T>.restrictedTo(
    choices: List<String>,
): CommandArgumentType<S, T> {
    return CommandArgumentType(
        syntax = syntax,
        isSuspending = isSuspending,
        permissions = permissions,
        suggestions = suggestions,
        format = format,
        resolve = resolve,
        choices = choices,
    )
}

private fun <S : Audience, B, T> CommandArgumentType<S, B>.convertedTo(
    format: ((T) -> String)?,
    isSuspending: Boolean,
    resolve: suspend ArgumentContext<S>.(Any) -> T,
): CommandArgumentType<S, T> {
    return CommandArgumentType(
        syntax = syntax,
        isSuspending = isSuspending,
        permissions = permissions,
        suggestions = suggestions,
        format = format,
        resolve = resolve,
        choices = choices,
    )
}

private fun <S : Audience, T> CommandArgumentType<S, T>.withSuggestions(
    suggestions: TypeSuggestions<S>,
): CommandArgumentType<S, T> {
    return CommandArgumentType(
        syntax = syntax,
        isSuspending = isSuspending,
        permissions = permissions,
        suggestions = suggestions,
        format = format,
        resolve = resolve,
        choices = choices,
    )
}
