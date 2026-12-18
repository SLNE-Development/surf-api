package dev.slne.surf.api.serialization.java.datetime.datetime.offset

import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter

typealias SerializableOffsetDateTime = @Serializable(
    with = OffsetDateTimeSerializer::class,
) OffsetDateTime

/**
 * Serializes an [OffsetDateTime] as an ISO-8601 string, for example
 * `2026-11-21T13:37:42.123456789+05:30`.
 *
 * Offset and nanoseconds survive a round trip. Decoding throws [SerializationException] for text
 * that is not an ISO-8601 offset date-time.
 */
object OffsetDateTimeSerializer : KSerializer<OffsetDateTime> {
    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.java.datetime.datetime.OffsetDateTime",
        PrimitiveKind.STRING,
    )

    override fun serialize(encoder: Encoder, value: OffsetDateTime) {
        encoder.encodeString(value.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
    }

    override fun deserialize(decoder: Decoder): OffsetDateTime {
        val text = decoder.decodeString()

        return decodeOrThrow("an ISO-8601 offset date-time") {
            OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
        }
    }
}
