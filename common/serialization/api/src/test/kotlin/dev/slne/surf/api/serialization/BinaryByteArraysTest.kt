@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization

import dev.slne.surf.api.serialization.java.crypt.publickey.PublicKeySerializer
import dev.slne.surf.api.serialization.java.ip.inet.InetAddressBytesSerializer
import kotlinx.serialization.BinaryFormat
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.cbor.ByteString
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.protobuf.ProtoBuf
import java.net.InetAddress
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins the bytes that binary formats write for the serializers that write Base64 in JSON. The
 * expected values were captured before the serializers wrote Base64 in JSON.
 */
class BinaryByteArraysTest {

    @Serializable
    private data class Addresses(
        @ByteString val marked: @Serializable(InetAddressBytesSerializer::class) InetAddress,
        val plain: @Serializable(InetAddressBytesSerializer::class) InetAddress,
        val optional: @Serializable(InetAddressBytesSerializer::class) InetAddress?,
        val list: List<@Serializable(InetAddressBytesSerializer::class) InetAddress>,
        val map: Map<String, @Serializable(InetAddressBytesSerializer::class) InetAddress>,
    )

    private val address = InetAddress.getByAddress(byteArrayOf(10, 0, 0, -3))
    private val addresses = Addresses(
        marked = address,
        plain = address,
        optional = address,
        list = listOf(address),
        map = mapOf("key" to address),
    )

    private val publicKey: PublicKey = KeyFactory.getInstance("Ed25519").generatePublic(
        X509EncodedKeySpec(
            HexFormat.of().parseHex(
                "302a300506032b6570032100" +
                    "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
            ),
        ),
    )

    private val byteStringCbor = Cbor { alwaysUseByteString = true }

    @Test
    fun `cbor writes an address as before`() {
        assertEncoded(Cbor, InetAddressBytesSerializer, address, CBOR_ADDRESS)
        assertEncoded(byteStringCbor, InetAddressBytesSerializer, address, CBOR_BYTE_STRING_ADDRESS)
        assertEncoded(Cbor, Addresses.serializer(), addresses, CBOR_ADDRESSES)
        assertEncoded(byteStringCbor, Addresses.serializer(), addresses, CBOR_BYTE_STRING_ADDRESSES)
    }

    @Test
    fun `cbor writes a public key as before`() {
        assertEncoded(Cbor, PublicKeySerializer, publicKey, CBOR_PUBLIC_KEY)
        assertEncoded(byteStringCbor, PublicKeySerializer, publicKey, CBOR_BYTE_STRING_PUBLIC_KEY)
    }

    @Test
    fun `protobuf writes an address as before`() {
        assertEncoded(ProtoBuf, InetAddressBytesSerializer, address, PROTOBUF_ADDRESS)
        assertEncoded(ProtoBuf, Addresses.serializer(), addresses, PROTOBUF_ADDRESSES)
    }

    @Test
    fun `protobuf writes a public key as before`() {
        assertEncoded(ProtoBuf, PublicKeySerializer, publicKey, PROTOBUF_PUBLIC_KEY)
    }

    private fun <T> assertEncoded(
        format: BinaryFormat,
        serializer: KSerializer<T>,
        value: T,
        expectedHex: String,
    ) {
        val bytes = format.encodeToByteArray(serializer, value)

        assertEquals(expectedHex, bytes.toHexString())
        assertEquals(value, format.decodeFromByteArray(serializer, bytes))
    }

    private companion object {
        const val PROTOBUF_PUBLIC_KEY =
            "0a054564445341122c302a300506032b6570032100d75a980182b10ab7d54bfed3c964073a0ee172" +
            "f3daa62325af021a68f707511a"
        const val CBOR_ADDRESS = "9f0a000022ff"
        const val CBOR_BYTE_STRING_ADDRESS = "440a0000fd"
        const val CBOR_ADDRESSES =
            "bf666d61726b6564440a0000fd65706c61696e9f0a000022ff686f7074696f6e616c9f0a000022ff" +
            "646c6973749f9f0a000022ffff636d6170bf636b65799f0a000022ffffff"
        const val CBOR_BYTE_STRING_ADDRESSES =
            "bf666d61726b6564440a0000fd65706c61696e440a0000fd686f7074696f6e616c440a0000fd646c" +
            "6973749f440a0000fdff636d6170bf636b6579440a0000fdffff"
        const val CBOR_PUBLIC_KEY =
            "bf69616c676f726974686d65456444534167656e636f6465649f1830182a1830050603182b186518" +
            "70031821003828185a386701387d384e0a3848382a184b21382c3836186407183a0e381e18722c38" +
            "25385918231825385002181a186828071851181affff"
        const val CBOR_BYTE_STRING_PUBLIC_KEY =
            "bf69616c676f726974686d65456444534167656e636f646564582c302a300506032b6570032100d7" +
            "5a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511aff"
        const val PROTOBUF_ADDRESS = "040a0000fd"
        const val PROTOBUF_ADDRESSES =
            "0a040a0000fd12040a0000fd1a040a0000fd22040a0000fd2a0b0a036b657912040a0000fd"
    }
}
