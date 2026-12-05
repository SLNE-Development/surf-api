package dev.slne.surf.api.serialization.java.ip.inetsocket

import dev.slne.surf.api.serialization.java.ip.CountingInetAddressResolver
import kotlinx.serialization.json.Json
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * FR-0013: [InetSocketAddressSerializer] must write the host string of an address as given, without
 * a reverse lookup, and an address created from an IP must survive an encode and decode round trip
 * unchanged.
 */
class FR0013ReproTest {

    private val literalAddress = InetAddress.getByAddress(CountingInetAddressResolver.STUB_ADDRESS)

    private fun original() = InetSocketAddress(literalAddress, 25565)

    @Test
    fun `the resolver stub is active in this jvm`() {
        val probe = InetAddress.getByAddress(CountingInetAddressResolver.STUB_ADDRESS)

        assertEquals(CountingInetAddressResolver.STUB_HOST_NAME, probe.hostName)
    }

    @Test
    fun `encoding an address created from an ip writes the ip without a reverse lookup`() {
        CountingInetAddressResolver.reset()

        val json = Json.encodeToString(InetSocketAddressSerializer, original())

        assertEquals(
            """{"hostname":"10.0.0.5","port":25565}""" to 0,
            json to CountingInetAddressResolver.reverseLookups.get(),
        )
    }

    @Test
    fun `an encode and decode round trip returns the original address`() {
        CountingInetAddressResolver.reset()
        val original = original()

        val json = Json.encodeToString(InetSocketAddressSerializer, original)
        val decoded = Json.decodeFromString(InetSocketAddressSerializer, json)

        assertEquals(original, decoded)
    }
}
