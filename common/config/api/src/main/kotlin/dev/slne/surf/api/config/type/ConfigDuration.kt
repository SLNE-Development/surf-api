package dev.slne.surf.api.config.type

import dev.slne.surf.api.config.serializer.SurfConfigSerializer
import org.spongepowered.configurate.serialize.ScalarSerializer
import org.spongepowered.configurate.serialize.SerializationException
import java.lang.reflect.AnnotatedType
import java.math.BigDecimal
import java.util.function.Predicate
import kotlin.time.Duration
import kotlin.time.DurationUnit
import kotlin.time.toDuration

/**
 * A configuration value holding a duration, written as an amount and a unit such as `30s`, `5m`,
 * `2h` or `1d`.
 *
 * Equality and hashing depend on [value] only. A value read from a file is written back with its
 * original spelling; a value built from a [Duration] is written in whole days, hours or minutes
 * when exact, otherwise in seconds. The class has no `copy`, so a changed duration is always a new
 * instance and a save writes it.
 */
class ConfigDuration private constructor(
    val value: Duration,
    private val text: String,
) {

    constructor(value: Duration) : this(value, format(value))

    fun asDuration(): Duration = value

    fun inWholeSeconds(): Long = value.inWholeSeconds

    override fun equals(other: Any?): Boolean = other is ConfigDuration && value == other.value

    override fun hashCode(): Int = value.hashCode()

    override fun toString(): String = "ConfigDuration($value)"

    companion object {
        private val DURATION_PATTERN = Regex(
            """^\s*(-?\d+(?:\.\d+)?)\s*([dhms])\s*$""",
            RegexOption.IGNORE_CASE,
        )

        @Throws(SerializationException::class)
        fun parse(input: String): ConfigDuration {
            val cleaned = input.trim()
            val match = DURATION_PATTERN.matchEntire(cleaned)
                ?: throw SerializationException(
                    ConfigDuration::class.java,
                    "$input is not a duration",
                )

            val amount = match.groupValues[1].toDoubleOrNull()
                ?: throw SerializationException(
                    ConfigDuration::class.java,
                    "$input is not a duration",
                )

            val unit = when (match.groupValues[2].lowercase()) {
                "d" -> DurationUnit.DAYS
                "h" -> DurationUnit.HOURS
                "m" -> DurationUnit.MINUTES
                "s" -> DurationUnit.SECONDS
                else -> throw SerializationException(
                    ConfigDuration::class.java,
                    "$input is not a duration",
                )
            }

            return ConfigDuration(amount.toDuration(unit), cleaned)
        }

        @Throws(SerializationException::class)
        fun format(duration: Duration): String {
            if (duration.isInfinite()) {
                throw SerializationException(
                    ConfigDuration::class.java,
                    "$duration is infinite and cannot be serialized",
                )
            }

            return when (duration) {
                duration.inWholeDays.toDuration(DurationUnit.DAYS) -> "${duration.inWholeDays}d"
                duration.inWholeHours.toDuration(DurationUnit.HOURS) -> "${duration.inWholeHours}h"
                duration.inWholeMinutes.toDuration(
                    DurationUnit.MINUTES,
                )
                    -> "${duration.inWholeMinutes}m"

                else -> "${duration.toDouble(DurationUnit.SECONDS).formatNumber()}s"
            }
        }
    }

    @SurfConfigSerializer
    internal class Serializer :
        ScalarSerializer.Annotated<ConfigDuration>(ConfigDuration::class.java) {
        override fun deserialize(type: AnnotatedType, obj: Any): ConfigDuration {
            return parse(obj.toString())
        }

        public override fun serialize(
            type: AnnotatedType,
            item: ConfigDuration,
            typeSupported: Predicate<Class<*>>,
        ): Any {
            return item.text
        }
    }
}

private fun Double.formatNumber(): String {
    return BigDecimal.valueOf(this).stripTrailingZeros().toPlainString()
}