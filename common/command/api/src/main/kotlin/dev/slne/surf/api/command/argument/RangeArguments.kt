package dev.slne.surf.api.command.argument

import dev.slne.surf.api.command.ArgumentContext
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.failTranslated
import dev.slne.surf.api.command.map
import net.kyori.adventure.audience.Audience

private const val RANGE_SEPARATOR = ".."

/**
 * A range of integers in vanilla's syntax: `1..5`, `1..`, `..5` or a single number.
 *
 * A bound that is left out is [Int.MIN_VALUE] or [Int.MAX_VALUE].
 */
fun integerRange(): CommandArgumentType<Audience, IntRange> {
    return word().map(
        format = { range -> writeRange(range.first, range.last) },
        mapper = { text ->
            val (min, max) = readBounds(
                text = text,
                smallest = Int.MIN_VALUE,
                largest = Int.MAX_VALUE,
                invalidBound = CommandFailureKey.INVALID_INTEGER,
                parse = String::toIntOrNull,
            )

            min..max
        },
    )
}

/**
 * A range of decimal numbers in vanilla's syntax: `0.5..2`, `0.5..`, `..2` or a single number.
 *
 * A bound that is left out is `-Double.MAX_VALUE` or [Double.MAX_VALUE].
 */
fun doubleRange(): CommandArgumentType<Audience, ClosedFloatingPointRange<Double>> {
    return word().map(
        format = { range -> writeRange(range.start, range.endInclusive) },
        mapper = { text ->
            val (min, max) = readBounds(
                text = text,
                smallest = -Double.MAX_VALUE,
                largest = Double.MAX_VALUE,
                invalidBound = CommandFailureKey.INVALID_DOUBLE,
                parse = ::parseDecimal,
            )

            min..max
        },
    )
}

private fun <T : Comparable<T>> ArgumentContext<*>.readBounds(
    text: String,
    smallest: T,
    largest: T,
    invalidBound: CommandFailureKey,
    parse: (String) -> T?,
): Pair<T, T> {
    val lower = text.substringBefore(RANGE_SEPARATOR)
    val upper = text.substringAfter(RANGE_SEPARATOR)
    if (lower.isEmpty() && upper.isEmpty()) failTranslated(CommandFailureKey.EMPTY_RANGE)

    val min = if (lower.isEmpty()) smallest else parse(lower) ?: failTranslated(invalidBound, lower)
    val max = if (upper.isEmpty()) largest else parse(upper) ?: failTranslated(invalidBound, upper)

    if (min > max) failTranslated(CommandFailureKey.SWAPPED_RANGE)

    return min to max
}

/**
 * Returns the number that [text] writes with digits, a sign and a decimal point only, or `null`.
 */
private fun parseDecimal(text: String): Double? {
    if (!text.all { character -> character.isDigit() || character == '-' || character == '.' }) {
        return null
    }

    return text.toDoubleOrNull()?.takeIf { number -> number.isFinite() }
}

private fun writeRange(min: Number, max: Number): String {
    val lower = plainDecimal(min)
    if (min == max) return lower

    return "$lower$RANGE_SEPARATOR${plainDecimal(max)}"
}
