package dev.slne.surf.api.serialization.java.number.bigdecimal

import dev.slne.surf.api.serialization.decodeOrThrow
import dev.slne.surf.api.serialization.java.number.bigint.BigIntegerSerializer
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
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

typealias SerializableBigDecimal = @Serializable(with = BigDecimalSerializer::class) BigDecimal

object BigDecimalSerializer : KSerializer<BigDecimal> {
    private val bigIntegerSerializer = ContextualSerializer(
        BigInteger::class,
        BigIntegerSerializer,
        emptyArray(),
    )

    override val descriptor = buildClassSerialDescriptor("surf.api.java.number.BigDecimal") {
        element("unscaledValue", bigIntegerSerializer.descriptor)
        element<Int>("scale", isOptional = true)
        element<Int>("precision", isOptional = true)
    }

    override fun serialize(
        encoder: Encoder,
        value: BigDecimal,
    ) {
        encoder.encodeStructure(descriptor) {
            encodeSerializableElement(descriptor, 0, bigIntegerSerializer, value.unscaledValue())
            encodeIntElement(descriptor, 1, value.scale())
            encodeIntElement(descriptor, 2, value.precision())
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    override fun deserialize(decoder: Decoder): BigDecimal {
        return decoder.decodeStructure(descriptor) {
            var unscaledValue: BigInteger? = null
            var scale: Int? = null
            var precision: Int? = null

            if (decodeSequentially()) {
                unscaledValue = decodeSerializableElement(descriptor, 0, bigIntegerSerializer)
                scale = decodeNullableSerializableElement(descriptor, 1, Int.serializer())
                precision = decodeNullableSerializableElement(descriptor, 2, Int.serializer())
            } else while (true) {
                when (val index = decodeElementIndex(descriptor)) {
                    0 -> unscaledValue = decodeSerializableElement(
                        descriptor,
                        0,
                        bigIntegerSerializer,
                    )

                    1 -> scale = decodeIntElement(descriptor, 1)
                    2 -> precision = decodeIntElement(descriptor, 2)
                    CompositeDecoder.DECODE_DONE -> break
                    else -> descriptor.unexpectedIndex(index)
                }
            }

            val unscaled = unscaledValue ?: descriptor.missingField("unscaledValue")

            decodeOrThrow("a decimal with a scale and a precision") {
                if (precision == null) {
                    BigDecimal(unscaled, scale ?: 0)
                } else {
                    BigDecimal(unscaled, scale ?: 0, MathContext(precision))
                }
            }
        }
    }
}