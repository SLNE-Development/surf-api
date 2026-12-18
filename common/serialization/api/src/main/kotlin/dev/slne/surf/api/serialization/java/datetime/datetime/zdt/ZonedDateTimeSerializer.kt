package dev.slne.surf.api.serialization.java.datetime.datetime.zdt

import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

typealias SerializableZonedDateTime = @Serializable(
    with = ZonedDateTimeSerializer::class,
) ZonedDateTime

/**
 * Serializes a [ZonedDateTime] as an ISO-8601 string with its zone, for example
 * `2026-11-21T13:37:42.123456789+01:00[Europe/Berlin]`.
 *
 * Zone, offset and nanoseconds survive a round trip, so the later offset of a daylight saving
 * overlap stays the later one. Decoding throws [SerializationException] for text that is not an
 * ISO-8601 zoned date-time.
 */
object ZonedDateTimeSerializer : KSerializer<ZonedDateTime> {
    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.java.datetime.datetime.ZonedDateTime",
        PrimitiveKind.STRING,
    )

    override fun serialize(encoder: Encoder, value: ZonedDateTime) {
        encoder.encodeString(value.format(DateTimeFormatter.ISO_ZONED_DATE_TIME))
    }

    override fun deserialize(decoder: Decoder): ZonedDateTime {
        val text = decoder.decodeString()

        return decodeOrThrow("an ISO-8601 zoned date-time") {
            ZonedDateTime.parse(text, DateTimeFormatter.ISO_ZONED_DATE_TIME)
        }
    }
}
