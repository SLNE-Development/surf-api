@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor

/**
 * Runs [block], which creates a value from decoded input, and rethrows every failure that is not
 * a [SerializationException] as one, with the original failure as its cause.
 *
 * JSON wraps what a custom serializer throws, but binary formats such as CBOR pass it on
 * unchanged. A decoder that wraps its value factory in this function fails with a
 * [SerializationException] in every format.
 *
 * @param expected what the input has to be, for the message
 */
@Throws(SerializationException::class)
inline fun <T> decodeOrThrow(expected: String, block: () -> T): T {
    try {
        return block()
    } catch (e: SerializationException) {
        throw e
    } catch (e: Exception) {
        throw SerializationException("Cannot decode $expected: ${e.message}", e)
    }
}

/**
 * Throws a [MissingFieldException] for the element [name] of this descriptor.
 */
@Throws(MissingFieldException::class)
fun SerialDescriptor.missingField(name: String): Nothing {
    throw MissingFieldException(name, serialName)
}

/**
 * Throws a [SerializationException] for an element [index] that this descriptor does not declare.
 */
@Throws(SerializationException::class)
fun SerialDescriptor.unexpectedIndex(index: Int): Nothing {
    throw SerializationException("Unexpected element index $index in $serialName")
}

/**
 * Throws a [SerializationException] unless a decoded array has [expected] elements.
 */
@Throws(SerializationException::class)
fun requireArraySize(actual: Int, expected: Int) {
    if (actual != expected) {
        throw SerializationException("Expected an array of size $expected, got $actual")
    }
}
