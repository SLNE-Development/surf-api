package dev.slne.surf.api.serialization.java.uuid

import dev.slne.surf.api.serialization.decodeOrThrow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.util.*

typealias SerializableStringUUID = @Serializable(with = JavaUUIDStringSerializer::class) UUID

/**
 * Serializes a [UUID] as its dashed string, for example `00112233-4455-6677-8899-aabbccddeeff`.
 *
 * Decoding also accepts the 32 hexadecimal digits without dashes. Any other text is parsed by
 * [UUID.fromString], which is lenient about short dashed forms; text it rejects throws
 * [SerializationException].
 */
object JavaUUIDStringSerializer : KSerializer<UUID> {
    private const val UNDASHED_LENGTH = 32
    private const val DASHED_LENGTH = 36

    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.java.uuid.StringUuid",
        PrimitiveKind.STRING,
    )

    override fun serialize(encoder: Encoder, value: UUID) {
        encoder.encodeString(value.toString())
    }

    override fun deserialize(decoder: Decoder): UUID {
        val input = decoder.decodeString()

        return decodeOrThrow("a UUID") { UUID.fromString(dashed(input)) }
    }

    private fun dashed(input: String): String {
        if (input.length != UNDASHED_LENGTH) return input

        return buildString(DASHED_LENGTH) {
            append(input, 0, 8)
            append('-')
            append(input, 8, 12)
            append('-')
            append(input, 12, 16)
            append('-')
            append(input, 16, 20)
            append('-')
            append(input, 20, UNDASHED_LENGTH)
        }
    }
}
