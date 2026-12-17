@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.adventure.component.decoration

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.serializer
import net.kyori.adventure.text.format.TextDecoration

typealias SerializableTextDecoration = @Serializable(
    with = AdventureTextDecorationSerializer::class,
) TextDecoration

object AdventureTextDecorationSerializer : KSerializer<TextDecoration> {
    private val enumSerializer = serializer<TextDecoration>()

    override val descriptor: SerialDescriptor = SerialDescriptor(
        "surf.api.adventure.TextDecoration",
        enumSerializer.descriptor,
    )

    override fun serialize(encoder: Encoder, value: TextDecoration) {
        encoder.encodeSerializableValue(enumSerializer, value)
    }

    override fun deserialize(decoder: Decoder): TextDecoration {
        return decoder.decodeSerializableValue(enumSerializer)
    }
}