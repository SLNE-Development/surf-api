package dev.slne.surf.api.serialization.spongepowered.math.vector.v2d

import dev.slne.surf.api.serialization.requireArraySize
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.DoubleArraySerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.spongepowered.math.vector.Vector2d

typealias SerializableVector2d = @Serializable(with = SpongeVector2dSerializer::class) Vector2d

object SpongeVector2dSerializer : KSerializer<Vector2d> {
    private val doubleArraySerializer = DoubleArraySerializer()
    override val descriptor = SerialDescriptor(
        "surf.api.sponge.Vector2d",
        doubleArraySerializer.descriptor,
    )

    override fun serialize(
        encoder: Encoder,
        value: Vector2d,
    ) {
        encoder.encodeSerializableValue(doubleArraySerializer, doubleArrayOf(value.x(), value.y()))
    }

    override fun deserialize(decoder: Decoder): Vector2d {
        val array = decoder.decodeSerializableValue(doubleArraySerializer)
        requireArraySize(array.size, 2)

        return Vector2d(array[0], array[1])
    }
}