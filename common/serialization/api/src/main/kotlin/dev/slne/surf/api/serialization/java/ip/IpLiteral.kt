package dev.slne.surf.api.serialization.java.ip

import java.net.InetAddress

/**
 * Parses [text] as an IPv4 or IPv6 literal, or returns `null` when it is anything else, such as a
 * host name.
 *
 * Never performs a DNS lookup. An IPv6 literal may carry a numeric scope (`fe80::1%2`) or the name
 * of an existing local interface that has an IPv6 address, as with [InetAddress.getByName].
 */
internal fun parseIpLiteralOrNull(text: String): InetAddress? {
    return try {
        InetAddress.ofLiteral(text)
    } catch (_: IllegalArgumentException) {
        null
    }
}
