package dev.slne.surf.api.serialization.spongepowered.math.matrix.m2f

import dev.slne.surf.api.serialization.requireArraySize
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.FloatArraySerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import org.spongepowered.math.matrix.Matrix2f

typealias SerializableMatrix2f = @Serializable(with = SpongeMatrix2fSerializer::class) Matrix2f

object SpongeMatrix2fSerializer : KSerializer<Matrix2f> {
    private val arraySerializer = FloatArraySerializer()
    override val descriptor = SerialDescriptor(
        "surf.api.sponge.Matrix2f",
        arraySerializer.descriptor,
    )

    override fun serialize(
        encoder: Encoder,
        value: Matrix2f,
    ) {
        encoder.encodeSerializableValue(arraySerializer, value.toArray())
    }

    override fun deserialize(decoder: Decoder): Matrix2f {
        val array = decoder.decodeSerializableValue(arraySerializer)
        requireArraySize(array.size, 4)

        return Matrix2f(
            array[0], array[1],
            array[2], array[3],
        )
    }
}