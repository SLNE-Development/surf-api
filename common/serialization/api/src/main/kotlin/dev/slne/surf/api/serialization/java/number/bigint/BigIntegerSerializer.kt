package dev.slne.surf.api.serialization.java.number.bigint

import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.math.BigInteger

typealias SerializableBigInteger = @Serializable(with = BigIntegerSerializer::class) BigInteger

object BigIntegerSerializer : KSerializer<BigInteger> {
    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.java.number.BigInteger",
        PrimitiveKind.STRING,
    )

    override fun serialize(
        encoder: Encoder,
        value: BigInteger,
    ) {
        encoder.encodeString(value.toString())
    }

    override fun deserialize(decoder: Decoder): BigInteger {
        val value = decoder.decodeString()

        return decodeOrThrow("a decimal integer") { BigInteger(value) }
    }
}