package dev.slne.surf.api.serialization.java.ip.inet

import dev.slne.surf.api.serialization.java.ip.CountingInetAddressResolver
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.net.Inet6Address
import java.net.InetAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class InetAddressSerializerTest {

    @Test
    fun `an ipv4 address survives a round trip without a lookup`() {
        CountingInetAddressResolver.reset()
        val original = InetAddress.getByAddress(CountingInetAddressResolver.STUB_ADDRESS)

        val json = Json.encodeToString(InetAddressSerializer, original)
        val decoded = Json.decodeFromString(InetAddressSerializer, json)

        assertEquals("\"10.0.0.5\"", json)
        assertEquals(original, decoded)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `an ipv6 address with a numeric scope survives a round trip without a lookup`() {
        CountingInetAddressResolver.reset()
        val original = InetAddress.ofLiteral("fe80::1%1")

        val json = Json.encodeToString(InetAddressSerializer, original)
        val decoded = Json.decodeFromString(InetAddressSerializer, json)

        assertEquals("\"fe80:0:0:0:0:0:0:1%1\"", json)
        assertEquals(original, decoded)
        assertEquals(1, (decoded as Inet6Address).scopeId)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `decoding a host name fails without a lookup`() {
        CountingInetAddressResolver.reset()

        assertFailsWith<SerializationException> {
            Json.decodeFromString(InetAddressSerializer, "\"a.example\"")
        }
        CountingInetAddressResolver.assertNoLookups()
    }
}
