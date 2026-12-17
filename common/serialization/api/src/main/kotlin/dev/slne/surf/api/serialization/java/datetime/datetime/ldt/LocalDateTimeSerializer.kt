@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.java.datetime.datetime.ldt

import dev.slne.surf.api.serialization.java.datetime.date.local.LocalDateSerializer
import dev.slne.surf.api.serialization.java.datetime.time.local.LocalTimeSerializer
import dev.slne.surf.api.serialization.missingField
import dev.slne.surf.api.serialization.unexpectedIndex
import kotlinx.serialization.ContextualSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.*
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

typealias SerializableLocalDateTime = @Serializable(
    with = LocalDateTimeSerializer::class,
) LocalDateTime

object LocalDateTimeSerializer : KSerializer<LocalDateTime> {
    private val dateSerializer = ContextualSerializer(
        LocalDate::class,
        LocalDateSerializer,
        emptyArray(),
    )
    private val timeSerializer = ContextualSerializer(
        LocalTime::class,
        LocalTimeSerializer,
        emptyArray(),
    )

    override val descriptor = buildClassSerialDescriptor(
        "surf.api.java.datetime.datetime.LocalDateTime",
    ) {
        element("date", dateSerializer.descriptor)
        element("time", timeSerializer.descriptor)
    }

    override fun serialize(
        encoder: Encoder,
        value: LocalDateTime,
    ) {
        encoder.encodeStructure(descriptor) {
            encodeSerializableElement(descriptor, 0, dateSerializer, value.toLocalDate())
            encodeSerializableElement(descriptor, 1, timeSerializer, value.toLocalTime())
        }
    }

    override fun deserialize(
        decoder: Decoder,
    ): LocalDateTime {
        return decoder.decodeStructure(descriptor) {
            var date: LocalDate? = null
            var time: LocalTime? = null

            if (decodeSequentially()) {
                date = decodeSerializableElement(descriptor, 0, dateSerializer)
                time = decodeSerializableElement(descriptor, 1, timeSerializer)
            } else while (true) {
                when (val index = decodeElementIndex(descriptor)) {
                    0 -> date = decodeSerializableElement(descriptor, 0, dateSerializer)
                    1 -> time = decodeSerializableElement(descriptor, 1, timeSerializer)
                    CompositeDecoder.DECODE_DONE -> break
                    else -> descriptor.unexpectedIndex(index)
                }
            }

            LocalDateTime.of(
                date ?: descriptor.missingField("date"),
                time ?: descriptor.missingField("time"),
            )
        }
    }
}