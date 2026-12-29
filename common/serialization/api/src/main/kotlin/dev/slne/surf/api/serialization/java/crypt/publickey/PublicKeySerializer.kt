package dev.slne.surf.api.serialization.java.crypt.publickey

import dev.slne.surf.api.serialization.Base64InJsonByteArraySerializer
import dev.slne.surf.api.serialization.decodeOrThrow
import dev.slne.surf.api.serialization.missingField
import dev.slne.surf.api.serialization.unexpectedIndex
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.*
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec

/**
 * Serializes an X.509 [PublicKey] as its `algorithm` and its `encoded` bytes, which are a Base64
 * string in JSON.
 */
object PublicKeySerializer : KSerializer<PublicKey> {
    // KeyFactory is not thread-safe, so we cache them per thread
    private val keyFactoryCache = ThreadLocal.withInitial<MutableMap<String, KeyFactory>> {
        HashMap(4)
    }

    override val descriptor = buildClassSerialDescriptor("surf.api.java.crypt.PublicKey") {
        element<String>("algorithm")
        element<ByteArray>("encoded")
    }

    override fun serialize(encoder: Encoder, value: PublicKey) {
        val format = value.format
        require(format == "X.509") {
            "PublicKey must be in X.509 format, but was '$format' (algorithm=${value.algorithm})"
        }

        val encoded = value.encoded
            ?: throw IllegalArgumentException(
                "PublicKey of algorithm '${value.algorithm}' does not support encoding",
            )

        encoder.encodeStructure(descriptor) {
            encodeStringElement(descriptor, 0, value.algorithm)
            encodeSerializableElement(descriptor, 1, Base64InJsonByteArraySerializer, encoded)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    override fun deserialize(decoder: Decoder): PublicKey {
        return decoder.decodeStructure(descriptor) {
            var algorithm: String? = null
            var encoded: ByteArray? = null

            if (decodeSequentially()) {
                algorithm = decodeStringElement(descriptor, 0)
                encoded = decodeSerializableElement(descriptor, 1, Base64InJsonByteArraySerializer)
            } else while (true) {
                when (val index = decodeElementIndex(descriptor)) {
                    0 -> algorithm = decodeStringElement(descriptor, 0)
                    1 -> encoded = decodeSerializableElement(
                        descriptor,
                        1,
                        Base64InJsonByteArraySerializer,
                    )
                    CompositeDecoder.DECODE_DONE -> break
                    else -> descriptor.unexpectedIndex(index)
                }
            }

            val keyAlgorithm = algorithm ?: descriptor.missingField("algorithm")
            val keyBytes = encoded ?: descriptor.missingField("encoded")

            decodeOrThrow("an X.509 public key of algorithm '$keyAlgorithm'") {
                keyFactoryFor(keyAlgorithm).generatePublic(X509EncodedKeySpec(keyBytes))
            }
        }
    }

    private fun keyFactoryFor(algorithm: String): KeyFactory {
        val cache = keyFactoryCache.get()

        return cache.computeIfAbsent(algorithm) { KeyFactory.getInstance(algorithm) }
    }
}