package dev.slne.surf.api.serialization.java.ip

import java.net.InetAddress
import java.net.spi.InetAddressResolver
import java.net.spi.InetAddressResolver.LookupPolicy
import java.net.spi.InetAddressResolverProvider
import java.util.concurrent.atomic.AtomicInteger
import java.util.stream.Stream
import kotlin.test.assertEquals

/**
 * Registers [CountingInetAddressResolver] for the test JVM through `META-INF/services`.
 */
class CountingInetAddressResolverProvider : InetAddressResolverProvider() {
    override fun get(configuration: Configuration): InetAddressResolver {
        return CountingInetAddressResolver(configuration.builtinResolver())
    }

    override fun name(): String = "Counting test resolver"
}

/**
 * Counts every forward and reverse lookup of the test JVM before it delegates to the built-in
 * resolver.
 *
 * Two entries are answered locally: [STUB_ADDRESS] has the reverse name [STUB_HOST_NAME], and
 * [STUB_HOST_NAME] resolves to [STUB_OTHER_ADDRESS] followed by [STUB_ADDRESS].
 */
class CountingInetAddressResolver(private val delegate: InetAddressResolver) : InetAddressResolver {
    override fun lookupByName(host: String, policy: LookupPolicy): Stream<InetAddress> {
        forwardLookups.incrementAndGet()

        if (host != STUB_HOST_NAME) {
            return delegate.lookupByName(host, policy)
        }

        return Stream.of(
            InetAddress.getByAddress(host, STUB_OTHER_ADDRESS),
            InetAddress.getByAddress(host, STUB_ADDRESS),
        )
    }

    override fun lookupByAddress(addr: ByteArray): String {
        reverseLookups.incrementAndGet()

        if (!addr.contentEquals(STUB_ADDRESS)) {
            return delegate.lookupByAddress(addr)
        }

        return STUB_HOST_NAME
    }

    companion object {
        const val STUB_HOST_NAME = "a.example"

        val STUB_ADDRESS = byteArrayOf(10, 0, 0, 5)
        val STUB_OTHER_ADDRESS = byteArrayOf(10, 0, 0, 9)

        val forwardLookups = AtomicInteger()
        val reverseLookups = AtomicInteger()

        fun reset() {
            forwardLookups.set(0)
            reverseLookups.set(0)
        }

        fun assertNoLookups() {
            assertEquals(
                0 to 0,
                forwardLookups.get() to reverseLookups.get(),
                "forward and reverse lookups since reset",
            )
        }
    }
}
