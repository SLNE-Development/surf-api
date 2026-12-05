@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.java.ip.inet

import dev.slne.surf.api.serialization.java.ip.parseIpLiteralOrNull
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.net.InetAddress

typealias SerializableInetAddress = @Serializable(with = InetAddressSerializer::class) InetAddress

/**
 * Serializes an [InetAddress] as its address literal.
 *
 * Neither direction performs a DNS lookup. Decoding accepts only an IPv4 or IPv6 literal, with an
 * IPv6 scope if present, and throws a [SerializationException] for anything else, such as a host
 * name.
 */
object InetAddressSerializer : KSerializer<InetAddress> {
    override val descriptor = PrimitiveSerialDescriptor(
        "surf.api.java.ip.InetAddress",
        PrimitiveKind.STRING,
    )

    override fun serialize(
        encoder: Encoder,
        value: InetAddress,
    ) {
        encoder.encodeString(value.hostAddress)
    }

    override fun deserialize(decoder: Decoder): InetAddress {
        val text = decoder.decodeString()

        return parseIpLiteralOrNull(text)
            ?: throw SerializationException("Not an IP address literal: $text")
    }
}