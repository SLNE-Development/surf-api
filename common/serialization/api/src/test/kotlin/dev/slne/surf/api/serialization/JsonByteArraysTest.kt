package dev.slne.surf.api.serialization

import dev.slne.surf.api.serialization.java.crypt.publickey.PublicKeySerializer
import dev.slne.surf.api.serialization.java.ip.inet.InetAddressBytesSerializer
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.net.InetAddress
import java.security.KeyFactory
import java.security.PublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JsonByteArraysTest {

    @Serializable
    private data class Holder<T : Any>(val value: T, val present: T?, val absent: T?)

    private val ipv4 = InetAddress.getByAddress(byteArrayOf(10, 0, 0, -3))
    private val ipv6 = InetAddress.getByName("2001:db8::1")

    /**
     * The first Ed25519 test key of RFC 8032 in X.509 form.
     */
    private val publicKey: PublicKey = KeyFactory.getInstance("Ed25519").generatePublic(
        X509EncodedKeySpec(
            HexFormat.of().parseHex(
                "302a300506032b6570032100" +
                    "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a",
            ),
        ),
    )

    private val publicKeyBase64 = "MCowBQYDK2VwAyEA11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo="

    private val malformedBytes = listOf(
        "\"not base64\"",
        "\"Cg!!AA==\"",
        "\"C\"",
        "[10,0,0,128]",
        "[10,0,0,-129]",
        "[10,0,0,1.5]",
        "[10,0,0,null]",
        "[10,0,0,{}]",
        "{}",
        "null",
        "true",
        "10",
    )

    @Test
    fun `an address is a base64 string in every position`() {
        assertJsonPositions(InetAddressBytesSerializer, ipv4, "\"CgAA/Q==\"")
        assertJsonPositions(InetAddressBytesSerializer, ipv6, "\"IAENuAAAAAAAAAAAAAAAAQ==\"")
    }

    @Test
    fun `the encoded field of a public key is a base64 string in every position`() {
        assertJsonPositions(
            PublicKeySerializer,
            publicKey,
            """{"algorithm":"EdDSA","encoded":"$publicKeyBase64"}""",
        )
    }

    @Test
    fun `an address written as a list of numbers still decodes`() {
        assertEquals(ipv4, Json.decodeFromString(InetAddressBytesSerializer, "[10,0,0,-3]"))
        assertEquals(
            listOf(ipv6),
            Json.decodeFromString(
                ListSerializer(InetAddressBytesSerializer),
                "[[32,1,13,-72,0,0,0,0,0,0,0,0,0,0,0,1]]",
            ),
        )
    }

    @Test
    fun `a public key that surf-api 3 wrote still decodes`() {
        val json = """{"algorithm":"EdDSA","encoded":[48,42,48,5,6,3,43,101,112,3,33,0,-41,90,""" +
            """-104,1,-126,-79,10,-73,-43,75,-2,-45,-55,100,7,58,14,-31,114,-13,-38,-90,35,37,""" +
            """-81,2,26,104,-9,7,81,26]}"""

        assertEquals(publicKey, Json.decodeFromString(PublicKeySerializer, json))
        assertEquals(
            publicKey,
            Json.decodeFromJsonElement(PublicKeySerializer, Json.parseToJsonElement(json)),
        )
    }

    @Test
    fun `an address that is neither base64 nor a list of bytes is rejected`() {
        for (json in malformedBytes) {
            assertFailsWith<SerializationException>(json) {
                Json.decodeFromString(InetAddressBytesSerializer, json)
            }
        }
    }

    @Test
    fun `a public key with malformed encoded bytes is rejected`() {
        for (bytes in malformedBytes) {
            val json = """{"algorithm":"EdDSA","encoded":$bytes}"""

            assertFailsWith<SerializationException>(json) {
                Json.decodeFromString(PublicKeySerializer, json)
            }
        }
    }

    private fun <T : Any> assertJsonPositions(serializer: KSerializer<T>, value: T, json: String) {
        assertJson(serializer, value, json)
        assertJson(ListSerializer(serializer), listOf(value, value), "[$json,$json]")
        assertJson(
            MapSerializer(String.serializer(), serializer),
            mapOf("key" to value),
            """{"key":$json}""",
        )
        assertJson(
            Holder.serializer(serializer),
            Holder(value = value, present = value, absent = null),
            """{"value":$json,"present":$json,"absent":null}""",
        )
    }

    private fun <T> assertJson(serializer: KSerializer<T>, value: T, json: String) {
        val element = Json.parseToJsonElement(json)

        assertEquals(json, Json.encodeToString(serializer, value))
        assertEquals(element, Json.encodeToJsonElement(serializer, value))
        assertEquals(value, Json.decodeFromString(serializer, json))
        assertEquals(value, Json.decodeFromJsonElement(serializer, element))
    }
}
