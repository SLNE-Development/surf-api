package dev.slne.surf.api.serialization.spongepowered.math.matrix.m2d

import dev.slne.surf.api.serialization.requireArraySize
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.DoubleArraySerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.spongepowered.math.matrix.Matrix2d

typealias SerializableMatrix2d = @Serializable(with = SpongeMatrix2dSerializer::class) Matrix2d

object SpongeMatrix2dSerializer : KSerializer<Matrix2d> {
    private val arraySerializer = DoubleArraySerializer()
    override val descriptor = SerialDescriptor(
        "surf.api.sponge.Matrix2d",
        arraySerializer.descriptor,
    )

    override fun serialize(
        encoder: Encoder,
        value: Matrix2d,
    ) {
        encoder.encodeSerializableValue(arraySerializer, value.toArray())
    }

    override fun deserialize(decoder: Decoder): Matrix2d {
        val array = decoder.decodeSerializableValue(arraySerializer)
        requireArraySize(array.size, 4)

        return Matrix2d(
            array[0], array[1],
            array[2], array[3],
        )
    }
}