package dev.slne.surf.redis.sync

import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

/**
 * A value whose equality ignores [score], which its encoding carries.
 */
internal class Scored(val id: Int, val score: Int) {
    override fun equals(other: Any?): Boolean = other is Scored && other.id == id
    override fun hashCode(): Int = id
    override fun toString(): String = "Scored($id, $score)"
}

internal object ScoredSerializer : KSerializer<Scored> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("Scored", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: Scored) {
        encoder.encodeString("${value.id}:${value.score}")
    }

    override fun deserialize(decoder: Decoder): Scored {
        val (id, score) = decoder.decodeString().split(':')

        return Scored(id.toInt(), score.toInt())
    }
}
