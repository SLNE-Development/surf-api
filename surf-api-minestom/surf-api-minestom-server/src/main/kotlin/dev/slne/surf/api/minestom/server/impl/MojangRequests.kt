package dev.slne.surf.api.minestom.server.impl

import dev.slne.surf.api.core.service.MojangHosts
import dev.slne.surf.api.shared.api.util.InternalSurfApi

/**
 * Sends Minestom's own Mojang requests to the hosts in [MojangHosts].
 */
@OptIn(InternalSurfApi::class)
object MojangRequests {
    private val mojang = MojangHosts(null)

    internal var hosts = MojangHosts.current

    /**
     * Replaces the host of a Mojang URL and keeps every other URL, such as a custom
     * `minestom.auth.url`.
     */
    @JvmStatic
    fun redirect(url: String): String = redirect(url, hosts)

    internal fun redirect(url: String, hosts: MojangHosts): String {
        return when {
            url.startsWith("${mojang.session}/") -> hosts.session + url.removePrefix(mojang.session)
            url.startsWith("${mojang.services}/") -> hosts.services + url.removePrefix(mojang.services)
            url.startsWith("${mojang.profiles}/") -> hosts.profiles + url.removePrefix(mojang.profiles)
            else -> url
        }
    }
}
