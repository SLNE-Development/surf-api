@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.adventure.bossbar

import dev.slne.surf.api.serialization.adventure.component.AdventureComponentSerializer
import dev.slne.surf.api.serialization.decodeOrThrow
import dev.slne.surf.api.serialization.missingField
import dev.slne.surf.api.serialization.unexpectedIndex
import kotlinx.serialization.ContextualSerializer
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.*
import kotlinx.serialization.serializer
import net.kyori.adventure.bossbar.BossBar
import net.kyori.adventure.text.Component

object AdventureBossBarSerializer : KSerializer<BossBar> {
    private val componentSerializer = ContextualSerializer(
        Component::class,
        AdventureComponentSerializer,
        emptyArray(),
    )

    private val flagsSerializer = SetSerializer(serializer<BossBar.Flag>())

    override val descriptor = buildClassSerialDescriptor("surf.api.adventure.BossBar") {
        element("name", componentSerializer.descriptor)
        element<Float>("progress")
        element<BossBar.Color>("color")
        element<BossBar.Overlay>("overlay")
        element("flags", flagsSerializer.descriptor)
    }

    override fun serialize(
        encoder: Encoder,
        value: BossBar,
    ) {
        encoder.encodeStructure(descriptor) {
            encodeSerializableElement(descriptor, 0, componentSerializer, value.name())
            encodeFloatElement(descriptor, 1, value.progress())
            encodeSerializableElement(descriptor, 2, serializer<BossBar.Color>(), value.color())
            encodeSerializableElement(descriptor, 3, serializer<BossBar.Overlay>(), value.overlay())
            encodeSerializableElement(descriptor, 4, flagsSerializer, value.flags())
        }
    }

    override fun deserialize(decoder: Decoder): BossBar {
        return decoder.decodeStructure(descriptor) {
            var name: Component? = null
            var progress: Float? = null
            var color: BossBar.Color? = null
            var overlay: BossBar.Overlay? = null
            var flags: Set<BossBar.Flag>? = null

            if (decodeSequentially()) {
                name = decodeSerializableElement(descriptor, 0, componentSerializer)
                progress = decodeFloatElement(descriptor, 1)
                color = decodeSerializableElement(descriptor, 2, serializer<BossBar.Color>())
                overlay = decodeSerializableElement(descriptor, 3, serializer<BossBar.Overlay>())
                flags = decodeSerializableElement(descriptor, 4, flagsSerializer)
            } else {
                while (true) {
                    when (val index = decodeElementIndex(descriptor)) {
                        0 -> name = decodeSerializableElement(descriptor, 0, componentSerializer)

                        1 -> progress = decodeFloatElement(descriptor, 1)
                        2 -> color = decodeSerializableElement(
                            descriptor,
                            2,
                            serializer<BossBar.Color>(),
                        )

                        3 -> overlay = decodeSerializableElement(
                            descriptor,
                            3,
                            serializer<BossBar.Overlay>(),
                        )

                        4 -> flags = decodeSerializableElement(descriptor, 4, flagsSerializer)
                        CompositeDecoder.DECODE_DONE -> break
                        else -> descriptor.unexpectedIndex(index)
                    }
                }
            }

            decodeOrThrow("a boss bar") {
                BossBar.bossBar(
                    name ?: descriptor.missingField("name"),
                    progress ?: descriptor.missingField("progress"),
                    color ?: descriptor.missingField("color"),
                    overlay ?: descriptor.missingField("overlay"),
                    flags ?: emptySet(),
                )
            }
        }
    }
}