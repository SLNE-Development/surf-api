package dev.slne.surf.api.command.argument

import com.mojang.brigadier.StringReader
import com.mojang.brigadier.arguments.ArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.ArgumentContext
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.SuggestionContext
import dev.slne.surf.api.command.internal.ArgumentSyntax
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.TypeSuggestions
import dev.slne.surf.api.command.internal.failTranslated
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component

private const val SEPARATOR = ','

/**
 * One or more values of [element], separated by commas, such as `1,2, 3`.
 *
 * The list reads the rest of the line, because a comma cannot stand in an unquoted word, so no
 * argument can follow it. Each element is converted and checked like an argument of [element], and
 * [SuggestionContext.input] of its providers is the element being typed. Suggestions that come
 * from the Brigadier type of [element] are not offered.
 *
 * The Brigadier type of [element] parses each element without the command source, so a permission
 * check or a lookup that it makes in `parse(reader, source)` does not happen. Check permissions and
 * resolve against the source in `map` or `parse` of [element].
 *
 * @throws IllegalArgumentException if [element] reads the rest of the line itself
 */
fun <S : Audience, T> list(element: CommandArgumentType<S, T>): CommandArgumentType<S, List<T>> {
    require(!element.syntax.isGreedy) { "A list element cannot read the rest of the line." }

    val syntax = ArgumentSyntax(
        key = STRING_KEY,
        isGreedy = true,
        needsExecutor = element.syntax.needsExecutor,
        createType = { StringArgumentType.greedyString() },
    )
    val providers = element.suggestions.providers.map { provider -> forLastElement(provider) }
    val format = element.format?.let { format ->
        { values: List<T> -> values.joinToString(SEPARATOR.toString(), transform = format) }
    }

    return CommandArgumentType(
        syntax = syntax,
        isSuspending = element.isSuspending,
        permissions = element.permissions,
        suggestions = TypeSuggestions(isNativeKept = false, providers = providers),
        format = format,
        resolve = { parsed -> resolveElements(element, parsed as String) },
        choices = element.choices,
    )
}

private suspend fun <S : Audience, T> ArgumentContext<S>.resolveElements(
    element: CommandArgumentType<S, T>,
    line: String,
): List<T> {
    val parsedElements = parseElements(element.syntax.createType(), line)
    val values = ArrayList<T>(parsedElements.size)

    for ((text, parsed) in parsedElements) {
        values += element.resolve(ElementContext(this, text), parsed)
    }

    return values
}

/**
 * Splits [line] at its commas with [type], which keeps a comma inside quotes.
 *
 * @return the text and the parsed value of every element
 */
private fun ArgumentContext<*>.parseElements(
    type: ArgumentType<*>,
    line: String,
): List<Pair<String, Any>> {
    val reader = StringReader(line)
    val elements = ArrayList<Pair<String, Any>>()

    do {
        reader.skipWhitespace()
        val start = reader.cursor
        val parsed = parseElement(type, reader, start)
        val text = line.substring(start, reader.cursor)
        reader.skipWhitespace()

        if (text.isEmpty() || reader.canRead() && reader.peek() != SEPARATOR) {
            failElement(line, start)
        }
        elements += text to parsed

        val hasNext = reader.canRead()

        if (hasNext) {
            reader.skip()
        }
    } while (hasNext)

    return elements
}

private fun ArgumentContext<*>.parseElement(
    type: ArgumentType<*>,
    reader: StringReader,
    start: Int,
): Any {
    return try {
        checkNotNull(type.parse(reader))
    } catch (_: CommandSyntaxException) {
        failElement(reader.string, start)
    }
}

/**
 * Fails with the element that starts at [start], or with the whole list if that element is empty.
 */
private fun ArgumentContext<*>.failElement(line: String, start: Int): Nothing {
    val reader = StringReader(line)
    reader.cursor = start
    skipElement(reader)
    val element = line.substring(start, reader.cursor).trim()

    failTranslated(CommandFailureKey.INVALID_VALUE, element.ifEmpty { argumentInput })
}

/**
 * Returns a provider that runs [provider] for the element after the last separating comma.
 */
private fun <S : Audience> forLastElement(
    provider: suspend SuggestionContext<S>.() -> Unit,
): suspend SuggestionContext<S>.() -> Unit {
    return { provider(ElementSuggestionContext(this)) }
}

/**
 * The context of one element of a list.
 */
private class ElementContext<S : Audience>(
    private val list: ArgumentContext<S>,
    override val argumentInput: String,
) : ArgumentContext<S> by list

/**
 * The request for the element after the last separating comma of a list.
 */
private class ElementSuggestionContext<S : Audience>(
    private val list: SuggestionContext<S>,
) : SuggestionContext<S> by list {
    private val start = startOfLastElement(list.input)

    override val input: String = list.input.substring(start)

    override fun suggest(text: String, tooltip: Component?, offset: Int) {
        list.suggest(text = text, tooltip = tooltip, offset = start + offset)
    }
}

/**
 * Returns where the last element of [typed] starts. A comma inside quotes separates nothing.
 */
private fun startOfLastElement(typed: String): Int {
    val reader = StringReader(typed)

    while (true) {
        reader.skipWhitespace()
        val start = reader.cursor
        skipElement(reader)

        if (!reader.canRead()) return start
        reader.skip()
    }
}

/**
 * Moves [reader] to the comma that ends its element, or to the end of the line.
 */
private fun skipElement(reader: StringReader) {
    if (reader.canRead() && StringReader.isQuotedStringStart(reader.peek())) {
        try {
            reader.readQuotedString()
        } catch (_: CommandSyntaxException) {
            reader.cursor = reader.totalLength
        }
    }

    while (reader.canRead() && reader.peek() != SEPARATOR) {
        reader.skip()
    }
}
