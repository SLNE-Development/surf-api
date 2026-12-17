@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.adventure.title

import dev.slne.surf.api.serialization.adventure.component.AdventureComponentSerializer
import dev.slne.surf.api.serialization.decodeOrThrow
import dev.slne.surf.api.serialization.missingField
import dev.slne.surf.api.serialization.unexpectedIndex
import kotlinx.serialization.ContextualSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.title.Title
import kotlin.time.Duration
import kotlin.time.toJavaDuration
import kotlin.time.toKotlinDuration

typealias SerializableTitle = @Serializable(with = AdventureTitleSerializer::class) Title
typealias SerializableTitleTimes = @Serializable(
    with = AdventureTitleSerializer.AdventureTitleTimes::class,
) Title.Times

object AdventureTitleSerializer : KSerializer<Title> {
    private val componentSerializer = ContextualSerializer(
        Component::class,
        AdventureComponentSerializer,
        emptyArray(),
    )

    override val descriptor = buildClassSerialDescriptor("surf.api.adventure.Title") {
        element("title", componentSerializer.descriptor)
        element("subtitle", componentSerializer.descriptor)
        element("times", AdventureTitleTimes.descriptor, isOptional = true)
    }

    override fun serialize(
        encoder: Encoder,
        value: Title,
    ) {
        encoder.encodeStructure(descriptor) {
            encodeSerializableElement(
                descriptor,
                0,
                componentSerializer,
                value.title(),
            )
            encodeSerializableElement(
                descriptor,
                1,
                componentSerializer,
                value.subtitle(),
            )
            encodeNullableSerializableElement(
                descriptor,
                2,
                AdventureTitleTimes,
                value.times(),
            )
        }
    }

    override fun deserialize(decoder: Decoder): Title {
        return decoder.decodeStructure(descriptor) {
            var title: Component? = null
            var subtitle: Component? = null
            var times: Title.Times? = null

            if (decodeSequentially()) {
                title = decodeSerializableElement(
                    descriptor,
                    0,
                    componentSerializer,
                )
                subtitle = decodeSerializableElement(
                    descriptor,
                    1,
                    componentSerializer,
                )
                times = decodeNullableSerializableElement(
                    descriptor,
                    2,
                    AdventureTitleTimes,
                )
            } else while (true) {
                when (val index = decodeElementIndex(descriptor)) {
                    0 -> title = decodeSerializableElement(
                        descriptor,
                        0,
                        componentSerializer,
                    )

                    1 -> subtitle = decodeSerializableElement(
                        descriptor,
                        1,
                        componentSerializer,
                    )

                    2 -> times = decodeNullableSerializableElement(
                        descriptor,
                        2,
                        AdventureTitleTimes,
                    )

                    CompositeDecoder.DECODE_DONE -> break
                    else -> descriptor.unexpectedIndex(index)
                }
            }

            Title.title(
                title ?: descriptor.missingField("title"),
                subtitle ?: descriptor.missingField("subtitle"),
                times,
            )
        }
    }

    object AdventureTitleTimes : KSerializer<Title.Times> {
        override val descriptor = buildClassSerialDescriptor("surf.api.adventure.Title.Times") {
            element<Duration>("fade_in")
            element<Duration>("stay")
            element<Duration>("fade_out")
        }

        override fun serialize(
            encoder: Encoder,
            value: Title.Times,
        ) {
            encoder.encodeStructure(descriptor) {
                encodeSerializableElement(
                    descriptor,
                    0,
                    Duration.serializer(),
                    value.fadeIn().toKotlinDuration(),
                )
                encodeSerializableElement(
                    descriptor,
                    1,
                    Duration.serializer(),
                    value.stay().toKotlinDuration(),
                )
                encodeSerializableElement(
                    descriptor,
                    2,
                    Duration.serializer(),
                    value.fadeOut().toKotlinDuration(),
                )
            }
        }

        override fun deserialize(
            decoder: Decoder,
        ): Title.Times {
            return decoder.decodeStructure(descriptor) {
                var fadeIn: Duration = Duration.ZERO
                var stay: Duration = Duration.ZERO
                var fadeOut: Duration = Duration.ZERO

                if (decodeSequentially()) {
                    fadeIn = decodeDuration(0)
                    stay = decodeDuration(1)
                    fadeOut = decodeDuration(2)
                } else while (true) {
                    when (val index = decodeElementIndex(descriptor)) {
                        0 -> fadeIn = decodeDuration(0)
                        1 -> stay = decodeDuration(1)
                        2 -> fadeOut = decodeDuration(2)
                        CompositeDecoder.DECODE_DONE -> break
                        else -> descriptor.unexpectedIndex(index)
                    }
                }

                Title.Times.times(
                    fadeIn.toJavaDuration(),
                    stay.toJavaDuration(),
                    fadeOut.toJavaDuration(),
                )
            }
        }

        private fun CompositeDecoder.decodeDuration(index: Int): Duration {
            return decodeOrThrow("an ISO-8601 duration") {
                decodeSerializableElement(descriptor, index, Duration.serializer())
            }
        }
    }
}