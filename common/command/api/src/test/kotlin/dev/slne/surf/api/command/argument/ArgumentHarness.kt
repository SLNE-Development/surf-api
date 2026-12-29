package dev.slne.surf.api.command.argument

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.ArgumentContext
import dev.slne.surf.api.command.CommandArgument
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.SuggestionContext
import dev.slne.surf.api.messages.adventure.plain
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.TranslatableComponent
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * Reads [text] as a command line that ends in an argument of this type would.
 */
internal suspend fun <T> CommandArgumentType<Audience, T>.read(text: String): T {
    val reader = StringReader(text)
    val parsed: Any = checkNotNull(syntax.createType().parse(reader))
    check(!reader.canRead()) { "'$text' was not read completely." }

    return resolve(FakeArgumentContext(argumentInput = text), parsed)
}

/**
 * Returns the failure that reading [text] raises.
 */
internal suspend fun CommandArgumentType<Audience, *>.failureComponentFor(text: String): Component {
    val failure = assertFailsWith<CommandSyntaxException> { read(text) }

    return assertIs<ComponentLike>(failure.rawMessage).asComponent()
}

/**
 * Returns the key and the arguments of the translation in the failure that reading [text] raises,
 * written as `key(arguments)`.
 */
internal suspend fun CommandArgumentType<Audience, *>.failureFor(text: String): String {
    return translationIn(failureComponentFor(text))
}

/**
 * Returns the key and the arguments of the one translation in [failure].
 */
internal fun translationIn(failure: Component): String {
    val translation = failure.children()
        .filterIsInstance<TranslatableComponent>()
        .single()
    val arguments = translation.arguments()
        .joinToString { argument -> argument.asComponent().plain() }

    return "${translation.key()}($arguments)"
}

/**
 * Returns the command lines that accepting each suggestion for [input] results in.
 */
internal suspend fun CommandArgumentType<Audience, *>.suggestionsFor(input: String): List<String> {
    val request = RecordingSuggestionContext(input)

    for (provider in suggestions.providers) {
        provider(request)
    }

    return request.results
}

private class FakeArgumentContext(override val argumentInput: String) : ArgumentContext<Audience> {
    override val sender: Audience = Audience.empty()
    override val input: String = "test $argumentInput"
    override val name: String = "value"
    override val brigadier: CommandContext<*>
        get() = throw UnsupportedOperationException()

    override fun hasPermission(permission: String): Boolean = false

    override fun sendReply(message: Component) {
        throw UnsupportedOperationException()
    }

    override fun sendReply(message: Component, toSender: () -> Component) {
        throw UnsupportedOperationException()
    }

    override fun <T> CommandArgument<T>.invoke(): T = throw UnsupportedOperationException()
}

private class RecordingSuggestionContext(override val input: String) : SuggestionContext<Audience> {
    override val sender: Audience = Audience.empty()
    val results = ArrayList<String>()

    override suspend fun <T> CommandArgument<T>.invoke(): T = throw UnsupportedOperationException()

    override fun suggest(text: String, tooltip: Component?, offset: Int) {
        if (text.startsWith(input.substring(offset), ignoreCase = true)) {
            results += input.substring(0, offset) + text
        }
    }
}
