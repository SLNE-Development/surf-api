@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.java.ip.inetsocket

import dev.slne.surf.api.serialization.java.ip.parseIpLiteralOrNull
import dev.slne.surf.api.serialization.missingField
import dev.slne.surf.api.serialization.unexpectedIndex
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.*
import java.net.InetSocketAddress

/**
 * Serializes an [InetSocketAddress] as its host string and port.
 *
 * Neither direction performs a DNS lookup. Encoding writes [InetSocketAddress.getHostString]: the
 * host name the address was created with or that a reverse lookup cached, otherwise its address
 * literal. Decoding returns a resolved address for an IP literal, an IPv6 scope included, and an
 * unresolved one, see [InetSocketAddress.isUnresolved], for a host name; the caller resolves the
 * name itself.
 *
 * Decoding throws [MissingFieldException] when `hostname` or `port` is absent, and a
 * [SerializationException] when `hostname` is blank or `port` is outside 0 to 65535.
 */
object InetSocketAddressSerializer : KSerializer<InetSocketAddress> {
    private const val MAX_PORT = 65535

    override val descriptor = buildClassSerialDescriptor("surf.api.java.ip.InetSocketAddress") {
        element<String>("hostname")
        element<Int>("port")
    }

    override fun serialize(
        encoder: Encoder,
        value: InetSocketAddress,
    ) {
        encoder.encodeStructure(descriptor) {
            encodeStringElement(descriptor, 0, value.hostString)
            encodeIntElement(descriptor, 1, value.port)
        }
    }

    override fun deserialize(decoder: Decoder): InetSocketAddress {
        return decoder.decodeStructure(descriptor) {
            var hostname: String? = null
            var port: Int? = null

            if (decodeSequentially()) {
                hostname = decodeStringElement(descriptor, 0)
                port = decodeIntElement(descriptor, 1)
            } else while (true) {
                when (val index = decodeElementIndex(descriptor)) {
                    0 -> hostname = decodeStringElement(descriptor, 0)
                    1 -> port = decodeIntElement(descriptor, 1)
                    CompositeDecoder.DECODE_DONE -> break
                    else -> descriptor.unexpectedIndex(index)
                }
            }

            socketAddressOf(
                hostname ?: descriptor.missingField("hostname"),
                port ?: descriptor.missingField("port"),
            )
        }
    }

    private fun socketAddressOf(hostname: String, port: Int): InetSocketAddress {
        if (hostname.isBlank()) throw SerializationException("The hostname must not be blank")
        if (port !in 0..MAX_PORT) {
            throw SerializationException("The port must be in 0..$MAX_PORT, was $port")
        }

        val address = parseIpLiteralOrNull(hostname)
            ?: return InetSocketAddress.createUnresolved(hostname, port)

        return InetSocketAddress(address, port)
    }
}
