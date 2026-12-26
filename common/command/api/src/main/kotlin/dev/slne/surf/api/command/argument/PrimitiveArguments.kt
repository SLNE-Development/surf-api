package dev.slne.surf.api.command.argument

import com.mojang.brigadier.arguments.*
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.failTranslated
import dev.slne.surf.api.command.map
import dev.slne.surf.api.command.nativeArgument
import net.kyori.adventure.audience.Audience
import java.math.BigDecimal
import java.util.*

private const val BOUNDS_IN_WRONG_ORDER = "The minimum must not exceed the maximum."

private val UUID_PATTERN = Regex(
    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}",
    RegexOption.IGNORE_CASE,
)

/**
 * A boolean written as `true` or `false`.
 */
fun boolean(): CommandArgumentType<Audience, Boolean> {
    return nativeArgument("brigadier:bool") { BoolArgumentType.bool() }
        .writtenAs(Boolean::toString)
}

/**
 * An integer between [min] and [max], both inclusive.
 *
 * @throws IllegalArgumentException if [min] is greater than [max]
 */
fun integer(
    min: Int = Int.MIN_VALUE,
    max: Int = Int.MAX_VALUE,
): CommandArgumentType<Audience, Int> {
    require(min <= max) { BOUNDS_IN_WRONG_ORDER }

    return nativeArgument("brigadier:integer") { IntegerArgumentType.integer(min, max) }
        .writtenAs(Int::toString)
}

/**
 * A long between [min] and [max], both inclusive.
 *
 * @throws IllegalArgumentException if [min] is greater than [max]
 */
fun long(
    min: Long = Long.MIN_VALUE,
    max: Long = Long.MAX_VALUE,
): CommandArgumentType<Audience, Long> {
    require(min <= max) { BOUNDS_IN_WRONG_ORDER }

    return nativeArgument("brigadier:long") { LongArgumentType.longArg(min, max) }
        .writtenAs(Long::toString)
}

/**
 * A float between [min] and [max], both inclusive.
 *
 * @throws IllegalArgumentException if [min] is greater than [max] or a bound is not a number
 */
fun float(
    min: Float = -Float.MAX_VALUE,
    max: Float = Float.MAX_VALUE,
): CommandArgumentType<Audience, Float> {
    require(min <= max) { BOUNDS_IN_WRONG_ORDER }

    return nativeArgument("brigadier:float") { FloatArgumentType.floatArg(min, max) }
        .writtenAs(::plainDecimal)
}

/**
 * A double between [min] and [max], both inclusive.
 *
 * @throws IllegalArgumentException if [min] is greater than [max] or a bound is not a number
 */
fun double(
    min: Double = -Double.MAX_VALUE,
    max: Double = Double.MAX_VALUE,
): CommandArgumentType<Audience, Double> {
    require(min <= max) { BOUNDS_IN_WRONG_ORDER }

    return nativeArgument("brigadier:double") { DoubleArgumentType.doubleArg(min, max) }
        .writtenAs(::plainDecimal)
}

/**
 * A [UUID] in its dashed form of 36 characters.
 */
fun uuid(): CommandArgumentType<Audience, UUID> {
    return word().map(
        format = UUID::toString,
        mapper = { text ->
            if (!UUID_PATTERN.matches(text)) {
                failTranslated(CommandFailureKey.INVALID_UUID)
            }

            UUID.fromString(text)
        },
    )
}

/**
 * Returns this type with [format] as the text that a player types for a value.
 */
internal fun <T> CommandArgumentType<Audience, T>.writtenAs(
    format: (T) -> String,
): CommandArgumentType<Audience, T> {
    return map(format = format, mapper = { value -> value })
}

/**
 * Writes [number] without an exponent, which Brigadier cannot read.
 */
internal fun plainDecimal(number: Number): String {
    return BigDecimal(number.toString())
        .stripTrailingZeros()
        .toPlainString()
}
