package dev.slne.surf.api.command.argument

import dev.slne.surf.api.command.*
import net.kyori.adventure.audience.Audience
import java.util.*
import kotlin.enums.enumEntries

/**
 * One of the words of [values], converted into the value of the word. Case is ignored.
 *
 * The words are suggested. A value that is not a word, such as `#list`, is a definition error of
 * the command; declare it with [CommandScope.literal].
 *
 * @throws IllegalArgumentException if [values] is empty or two words differ in their case only
 */
fun <T> choice(values: Map<String, T>): CommandArgumentType<Audience, T> {
    require(values.isNotEmpty()) { "A choice needs at least one value." }

    val valuesByWord = TreeMap<String, T>(String.CASE_INSENSITIVE_ORDER)
    valuesByWord.putAll(values)
    require(valuesByWord.size == values.size) { "Two choices differ in their case only." }

    val words = ArrayList(values.keys)
    val wordsByValue = HashMap<T, String>()
    for ((word, value) in values) {
        wordsByValue.putIfAbsent(value, word)
    }

    return word()
        .filter { word -> word in valuesByWord }
        .map(
            format = { value -> wordsByValue.getValue(value) },
            mapper = { word -> valuesByWord.getValue(word) },
        )
        .restrictedTo(words)
        .suggests { words }
}

/**
 * One of [words], returned in the spelling it has here. Case is ignored.
 *
 * ```kotlin
 * val prefix = argument("prefix", choice("--system", "--warn").optional())
 * ```
 *
 * @throws IllegalArgumentException if [words] is empty or two of them differ in their case only
 */
fun choice(vararg words: String): CommandArgumentType<Audience, String> {
    return choice(words.associateWith { word -> word })
}

/**
 * One of the entries of [E], written as [format] writes it. Case is ignored.
 *
 * The written forms are suggested. A form that is not a word is a definition error of the command.
 *
 * @throws IllegalArgumentException if [E] has no entry or two entries are written alike
 */
inline fun <reified E : Enum<E>> enum(
    noinline format: (E) -> String = { entry -> entry.name.lowercase() },
): CommandArgumentType<Audience, E> {
    val entries = enumEntries<E>()
    val entriesByWord = entries.associateBy(format)
    require(entriesByWord.size == entries.size) { "Two entries of the enum are written alike." }

    return choice(entriesByWord)
}
