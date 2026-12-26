package dev.slne.surf.api.command.argument

import dev.slne.surf.api.command.*
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.failTranslated
import net.kyori.adventure.audience.Audience
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

private val UNIT_SUFFIXES = listOf("w", "d", "h", "m", "s")

private val DURATION_PATTERN = Regex(
    """(?:(\d+)w)?(?:(\d+)d)?(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?""",
    RegexOption.IGNORE_CASE,
)

private const val DAYS_PER_WEEK = 7

/**
 * A duration such as `30s`, `90m` or `1d12h`.
 *
 * It is written as amounts of weeks `w`, days `d`, hours `h`, minutes `m` and seconds `s`, each
 * at most once and in this order. Case is ignored. The units are suggested after a number. A value
 * given to [suggestsValues] is written in whole seconds: fractions of a second are dropped.
 */
fun duration(): CommandArgumentType<Audience, Duration> {
    return word()
        .map(
            format = ::writeDuration,
            mapper = { text ->
                parseDuration(text)
                    ?: failTranslated(CommandFailureKey.INVALID_VALUE, argumentInput)
            },
        )
        .suggestsWith { suggestUnits() }
}

private fun SuggestionContext<*>.suggestUnits() {
    if (input.lastOrNull()?.isDigit() != true) return

    for (suffix in UNIT_SUFFIXES) {
        val candidate = input + suffix

        if (DURATION_PATTERN.matches(candidate)) {
            suggest(candidate)
        }
    }
}

private fun parseDuration(text: String): Duration? {
    val match = DURATION_PATTERN.matchEntire(text) ?: return null
    if (text.isEmpty()) return null

    val (weeks, days, hours, minutes, seconds) = match.destructured
    val amounts = listOf(
        amountOf(weeks, DurationUnit.DAYS)?.times(DAYS_PER_WEEK),
        amountOf(days, DurationUnit.DAYS),
        amountOf(hours, DurationUnit.HOURS),
        amountOf(minutes, DurationUnit.MINUTES),
        amountOf(seconds, DurationUnit.SECONDS),
    )
    if (null in amounts) return null

    val total = amounts
        .filterNotNull()
        .fold(Duration.ZERO, Duration::plus)

    return total.takeIf { duration -> duration.isFinite() }
}

/**
 * Returns [digits] in [unit], zero for no digits and `null` for a number too large to read.
 */
private fun amountOf(digits: String, unit: DurationUnit): Duration? {
    if (digits.isEmpty()) return Duration.ZERO

    return digits.toLongOrNull()?.toDuration(unit)
}

private fun writeDuration(duration: Duration): String {
    val amounts = duration.toComponents { days, hours, minutes, seconds, _ ->
        listOf(
            days / DAYS_PER_WEEK,
            days % DAYS_PER_WEEK,
            hours.toLong(),
            minutes.toLong(),
            seconds.toLong(),
        )
    }
    val written = amounts.zip(UNIT_SUFFIXES)
        .filter { (amount, _) -> amount != 0L }
        .joinToString(separator = "") { (amount, suffix) -> "$amount$suffix" }

    return written.ifEmpty { "0s" }
}
