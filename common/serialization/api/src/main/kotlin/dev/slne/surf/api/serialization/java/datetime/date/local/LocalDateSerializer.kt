package dev.slne.surf.api.serialization.java.datetime.date.local

import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate

typealias SerializableLocalDate = @Serializable(with = LocalDateSerializer::class) LocalDate

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.java.datetime.date.LocalDate",
        PrimitiveKind.LONG,
    )

    override fun serialize(encoder: Encoder, value: LocalDate) {
        encoder.encodeLong(value.toEpochDay())
    }

    override fun deserialize(decoder: Decoder): LocalDate {
        val epochDay = decoder.decodeLong()

        return decodeOrThrow("an epoch day") { LocalDate.ofEpochDay(epochDay) }
    }
}