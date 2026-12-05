package dev.slne.surf.api.serialization.java.ip.inetsocket

import dev.slne.surf.api.serialization.java.ip.CountingInetAddressResolver
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.*

class InetSocketAddressSerializerTest {

    @Test
    fun `decoding a host name leaves the address unresolved without a lookup`() {
        CountingInetAddressResolver.reset()

        val decoded = decode("""{"hostname":"a.example","port":25565}""")

        assertTrue(decoded.isUnresolved)
        assertEquals("a.example", decoded.hostString)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `encoding an unresolved address keeps the host name without a lookup`() {
        CountingInetAddressResolver.reset()

        val json = encode(InetSocketAddress.createUnresolved("a.example", 25565))

        assertEquals("""{"hostname":"a.example","port":25565}""", json)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `decoding an ip literal written by 3x yields the resolved address`() {
        CountingInetAddressResolver.reset()

        val decoded = decode("""{"hostname":"10.0.0.5","port":25565}""")

        assertEquals(InetSocketAddress(stubAddress(), 25565), decoded)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `an ipv6 address survives a round trip without a lookup`() {
        CountingInetAddressResolver.reset()
        val original = InetSocketAddress(InetAddress.getByAddress(ByteArray(16) { 1 }), 25565)

        val decoded = decode(encode(original))

        assertEquals(original, decoded)
        assertFalse(decoded.isUnresolved)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `an ipv6 address with a numeric scope survives a round trip without a lookup`() {
        CountingInetAddressResolver.reset()
        val original = InetSocketAddress(InetAddress.ofLiteral("fe80::1%1"), 25565)

        val decoded = decode(encode(original))

        assertEquals(original, decoded)
        assertEquals(1, (decoded.address as Inet6Address).scopeId)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `an address whose reverse lookup was cached keeps the cached name`() {
        val address = stubAddress()
        address.hostName
        CountingInetAddressResolver.reset()

        val json = encode(InetSocketAddress(address, 25565))
        val decoded = decode(json)

        assertEquals("""{"hostname":"a.example","port":25565}""", json)
        assertTrue(decoded.isUnresolved)
        CountingInetAddressResolver.assertNoLookups()
    }

    @Test
    fun `decoding a blank host name fails`() {
        assertFailsWith<SerializationException> {
            decode("""{"hostname":" ","port":25565}""")
        }
    }

    @Test
    fun `decoding without a host name fails`() {
        assertFailsWith<MissingFieldException> {
            decode("""{"port":25565}""")
        }
    }

    @Test
    fun `decoding without a port fails`() {
        assertFailsWith<MissingFieldException> {
            decode("""{"hostname":"a.example"}""")
        }
    }

    @Test
    fun `decoding a port outside the valid range fails`() {
        assertFailsWith<SerializationException> {
            decode("""{"hostname":"a.example","port":65536}""")
        }
        assertFailsWith<SerializationException> {
            decode("""{"hostname":"a.example","port":-1}""")
        }
    }

    private fun stubAddress(): InetAddress {
        return InetAddress.getByAddress(CountingInetAddressResolver.STUB_ADDRESS)
    }

    private fun encode(address: InetSocketAddress): String {
        return Json.encodeToString(InetSocketAddressSerializer, address)
    }

    private fun decode(json: String): InetSocketAddress {
        return Json.decodeFromString(InetSocketAddressSerializer, json)
    }
}
