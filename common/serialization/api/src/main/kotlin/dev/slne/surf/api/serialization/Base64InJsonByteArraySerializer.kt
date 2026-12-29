package dev.slne.surf.api.serialization

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ByteArraySerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonPrimitive
import java.util.*

/**
 * Serializes a [ByteArray] as a Base64 string (standard alphabet, with padding) in JSON and as
 * [ByteArraySerializer] does in every other format.
 *
 * From JSON it also reads the list of numbers that [ByteArraySerializer] writes.
 */
@InternalSurfApi
object Base64InJsonByteArraySerializer : KSerializer<ByteArray> {
    private val byteArraySerializer = ByteArraySerializer()
    private val stringSerializer = String.serializer()
    private val base64Encoder = Base64.getEncoder()
    private val base64Decoder = Base64.getDecoder()

    override val descriptor = SerialDescriptor(
        "surf.api.serialization.Base64InJsonByteArray",
        byteArraySerializer.descriptor,
    )

    override fun serialize(encoder: Encoder, value: ByteArray) {
        if (encoder is JsonEncoder) {
            // encodeString fails at the root of encodeToJsonElement: the descriptor is a list.
            encoder.encodeSerializableValue(stringSerializer, base64Encoder.encodeToString(value))
        } else {
            encoder.encodeSerializableValue(byteArraySerializer, value)
        }
    }

    override fun deserialize(decoder: Decoder): ByteArray {
        if (decoder !is JsonDecoder) {
            return decoder.decodeSerializableValue(byteArraySerializer)
        }

        return when (val element = decoder.decodeJsonElement()) {
            is JsonPrimitive if element.isString -> decodeOrThrow("a Base64 string") {
                base64Decoder.decode(element.content)
            }

            is JsonArray -> ByteArray(element.size) { index ->
                (element[index] as? JsonPrimitive)?.content?.toByteOrNull()
                    ?: throw SerializationException("Element $index of a byte list is not a byte")
            }

            else -> throw SerializationException("Expected a Base64 string or a list of bytes")
        }
    }
}
