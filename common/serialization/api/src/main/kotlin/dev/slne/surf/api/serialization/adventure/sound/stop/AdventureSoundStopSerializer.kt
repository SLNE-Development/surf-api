@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.adventure.sound.stop

import dev.slne.surf.api.serialization.adventure.key.AdventureKeySerializer
import dev.slne.surf.api.serialization.unexpectedIndex
import kotlinx.serialization.ContextualSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.*
import kotlinx.serialization.serializer
import net.kyori.adventure.key.Key
import net.kyori.adventure.sound.Sound
import net.kyori.adventure.sound.SoundStop

object AdventureSoundStopSerializer : KSerializer<SoundStop> {
    private val keySerializer = ContextualSerializer(
        Key::class,
        AdventureKeySerializer,
        emptyArray(),
    )

    override val descriptor = buildClassSerialDescriptor("surf.api.adventure.SoundStop") {
        element("source", serializer<Sound.Source>().descriptor, isOptional = true)
        element("sound", keySerializer.descriptor, isOptional = true)
    }

    override fun serialize(
        encoder: Encoder,
        value: SoundStop,
    ) {
        encoder.encodeStructure(descriptor) {
            encodeNullableSerializableElement(
                descriptor,
                0,
                serializer<Sound.Source>(),
                value.source(),
            )

            encodeNullableSerializableElement(
                descriptor,
                1,
                keySerializer,
                value.sound(),
            )
        }
    }

    override fun deserialize(decoder: Decoder): SoundStop {
        return decoder.decodeStructure(descriptor) {
            var source: Sound.Source? = null
            var sound: Key? = null

            if (decodeSequentially()) {
                source = decodeNullableSerializableElement(
                    descriptor,
                    0,
                    serializer<Sound.Source>(),
                )
                sound = decodeNullableSerializableElement(descriptor, 1, keySerializer)
            } else while (true) {
                when (val index = decodeElementIndex(descriptor)) {
                    0 -> source = decodeNullableSerializableElement(
                        descriptor,
                        0,
                        serializer<Sound.Source>(),
                    )

                    1 -> sound = decodeNullableSerializableElement(descriptor, 1, keySerializer)

                    CompositeDecoder.DECODE_DONE -> break
                    else -> descriptor.unexpectedIndex(index)
                }
            }

            when {
                source == null && sound == null -> SoundStop.all()
                source != null && sound != null -> SoundStop.namedOnSource(sound, source)
                source != null -> SoundStop.source(source)
                sound != null -> SoundStop.named(sound)
                else -> throw MatchException("Unreachable", null)
            }
        }
    }
}