package dev.slne.surf.nats.js.plain

import js.errors.RangeError
import kotlin.math.absoluteValue
import kotlin.time.Instant

/**
 * Text forms of the shared `surf.types.v1` values that `toPlain` produces.
 *
 * Every function throws a [RangeError] for a value that the JVM reader of the type rejects.
 */
internal object PlainFormats {
    private const val SECONDS_PER_MINUTE = 60
    private const val SECONDS_PER_HOUR = 3_600
    private const val NANOS_PER_MILLI = 1_000_000
    private const val NANOS_PER_MICRO = 1_000
    private const val MAX_NANOS = 999_999_999
    private const val MAX_OFFSET_SECONDS = 64_800
    private const val MAX_DURATION_SECONDS = 315_576_000_000L
    private const val MAX_RGB = 0xFFFFFFL
    private const val MAX_ARGB = 0xFFFFFFFFL
    private const val IPV4_BYTES = 4
    private const val IPV6_BYTES = 16

    /**
     * Formats a date as `uuuu-MM-dd`; a year below 0 or above 9999 carries a sign.
     */
    fun localDate(year: Int, month: Int, day: Int): String {
        requireIn(month, 1..12, "month")
        requireIn(day, 1..31, "day")

        val digits = year.absoluteValue.toString().padStart(4, '0')
        val sign = when {
            year < 0 -> "-"
            year > 9999 -> "+"
            else -> ""
        }

        return "$sign$digits-${twoDigits(month)}-${twoDigits(day)}"
    }

    /**
     * Formats a time as `HH:mm:ss`, followed by 3, 6 or 9 fraction digits unless [nanos] is 0.
     */
    fun localTime(hour: Int, minute: Int, second: Int, nanos: Int): String {
        requireIn(hour, 0..23, "hour")
        requireIn(minute, 0..59, "minute")
        requireIn(second, 0..59, "second")
        requireIn(nanos, 0..MAX_NANOS, "nanos")

        return "${twoDigits(hour)}:${twoDigits(minute)}:${twoDigits(second)}${fraction(nanos)}"
    }

    /**
     * Formats the instant [epochSeconds] and [nanos] at the UTC offset [offsetSeconds] as
     * `uuuu-MM-ddTHH:mm:ss` followed by the offset.
     */
    fun offsetDateTime(epochSeconds: Long, nanos: Int, offsetSeconds: Int): String {
        requireIn(nanos, 0..MAX_NANOS, "nanos")

        val offset = offset(offsetSeconds)
        val local = Instant.fromEpochSeconds(epochSeconds + offsetSeconds, nanos)
            .toString()
            .removeSuffix("Z")

        return local + offset
    }

    /**
     * Formats an offset date-time like [offsetDateTime], followed by `[zoneId]` unless the zone ID
     * only repeats the offset.
     */
    fun zonedDateTime(epochSeconds: Long, nanos: Int, offsetSeconds: Int, zoneId: String): String {
        val dateTime = offsetDateTime(epochSeconds, nanos, offsetSeconds)

        return if (zoneId == offset(offsetSeconds)) dateTime else "$dateTime[$zoneId]"
    }

    /**
     * Formats [offsetSeconds] as `Z` for 0, otherwise as `+HH:mm` with `:ss` for a second part.
     */
    fun offset(offsetSeconds: Int): String {
        requireIn(offsetSeconds, -MAX_OFFSET_SECONDS..MAX_OFFSET_SECONDS, "offset_seconds")
        if (offsetSeconds == 0) return "Z"

        val total = offsetSeconds.absoluteValue
        val hours = total / SECONDS_PER_HOUR
        val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
        val seconds = total % SECONDS_PER_MINUTE
        val sign = if (offsetSeconds < 0) "-" else "+"
        val time = "${twoDigits(hours)}:${twoDigits(minutes)}"

        return if (seconds == 0) "$sign$time" else "$sign$time:${twoDigits(seconds)}"
    }

    /**
     * Formats a duration as ISO-8601 `PT…H…M…S`, with a leading `-` for a negative duration.
     */
    fun duration(seconds: Long, nanos: Int): String {
        requireIn(seconds, -MAX_DURATION_SECONDS..MAX_DURATION_SECONDS, "seconds")
        requireIn(nanos, -MAX_NANOS..MAX_NANOS, "nanos")

        if (seconds > 0 && nanos < 0 || seconds < 0 && nanos > 0) {
            throw RangeError("The duration of $seconds seconds and $nanos nanos has mixed signs")
        }

        val total = seconds.absoluteValue
        val hours = total / SECONDS_PER_HOUR
        val minutes = total % SECONDS_PER_HOUR / SECONDS_PER_MINUTE
        val wholeSeconds = total % SECONDS_PER_MINUTE
        val fraction = nanos.absoluteValue.toString().padStart(9, '0').trimEnd('0')
        val text = StringBuilder()

        if (hours != 0L) {
            text.append(hours).append('H')
        }

        if (minutes != 0L) {
            text.append(minutes).append('M')
        }

        if (wholeSeconds != 0L || fraction.isNotEmpty() || text.isEmpty()) {
            text.append(wholeSeconds)

            if (fraction.isNotEmpty()) {
                text.append('.').append(fraction)
            }

            text.append('S')
        }

        val sign = if (seconds < 0 || nanos < 0) "-" else ""

        return "${sign}PT$text"
    }

    /**
     * Formats an address of 4 bytes as dotted decimals and one of 16 bytes in the compressed
     * lowercase form of RFC 5952.
     */
    fun ipAddress(address: ByteArray): String {
        return when (address.size) {
            IPV4_BYTES -> address.joinToString(separator = ".") { (it.toInt() and 0xFF).toString() }
            IPV6_BYTES -> ipv6(address)
            else -> throw RangeError(
                "An IP address holds $IPV4_BYTES or $IPV6_BYTES bytes, but has ${address.size}",
            )
        }
    }

    /**
     * Formats a `0xRRGGBB` color as `#rrggbb`.
     */
    fun textColor(rgb: Long): String {
        requireIn(rgb, 0..MAX_RGB, "rgb")

        return "#" + rgb.toString(16).padStart(6, '0')
    }

    /**
     * Formats a `0xAARRGGBB` color as the CSS notation `#rrggbbaa`.
     */
    fun shadowColor(argb: Long): String {
        requireIn(argb, 0..MAX_ARGB, "argb")

        val alpha = argb shr 24
        val rgb = argb and MAX_RGB

        return "#" + rgb.toString(16).padStart(6, '0') + alpha.toString(16).padStart(2, '0')
    }

    private fun ipv6(address: ByteArray): String {
        val groups = IntArray(8) { index ->
            (address[2 * index].toInt() and 0xFF shl 8) or (address[2 * index + 1].toInt() and 0xFF)
        }
        var bestStart = -1
        var bestLength = 0
        var start = 0

        while (start < groups.size) {
            if (groups[start] != 0) {
                start++
                continue
            }

            var end = start
            while (end < groups.size && groups[end] == 0) end++

            if (end - start > bestLength) {
                bestStart = start
                bestLength = end - start
            }

            start = end
        }

        if (bestLength < 2) return groups.joinToString(separator = ":") { it.toString(16) }

        val head = groups.take(bestStart).joinToString(separator = ":") { it.toString(16) }
        val tail = groups.drop(bestStart + bestLength).joinToString(separator = ":") {
            it.toString(16)
        }

        return "$head::$tail"
    }

    private fun fraction(nanos: Int): String {
        return when {
            nanos == 0 -> ""
            nanos % NANOS_PER_MILLI == 0 -> digits(nanos / NANOS_PER_MILLI, 3)
            nanos % NANOS_PER_MICRO == 0 -> digits(nanos / NANOS_PER_MICRO, 6)
            else -> digits(nanos, 9)
        }
    }

    private fun digits(value: Int, count: Int): String {
        return ".${value.toString().padStart(count, '0')}"
    }

    private fun twoDigits(value: Int): String {
        return value.toString().padStart(2, '0')
    }

    private fun <T : Comparable<T>> requireIn(value: T, range: ClosedRange<T>, name: String) {
        if (value !in range) throw RangeError("The $name $value is outside $range")
    }
}
