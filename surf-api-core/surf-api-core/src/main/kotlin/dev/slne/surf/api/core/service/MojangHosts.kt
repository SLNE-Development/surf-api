package dev.slne.surf.api.core.service

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.net.URI

/**
 * The hosts that answer Mojang requests: the network's auth server if there is one, else Mojang.
 *
 * Minecraft's authlib loads its endpoint URLs from the address in the system property
 * `minecraft.api.discovery.host`. An auth server serves Mojang's paths under the same origin as that
 * document, so the one property is enough. Addresses of Mojang itself do not name an auth server.
 */
@InternalSurfApi
class MojangHosts(discoveryUrl: String?) {
    private val authServer = discoveryUrl
        ?.let(URI::create)
        ?.takeUnless { url -> url.host.orEmpty().endsWith(".minecraftservices.com") }
        ?.let { url -> "${url.scheme}://${url.authority}" }

    val session: String = authServer ?: "https://sessionserver.mojang.com"
    val profiles: String = authServer ?: "https://api.mojang.com"
    val services: String = authServer ?: "https://api.minecraftservices.com"

    companion object {
        const val DISCOVERY_URL_PROPERTY = "minecraft.api.discovery.host"

        /**
         * The hosts for this JVM. The property is read once, on first use.
         */
        val current: MojangHosts by lazy { MojangHosts(System.getProperty(DISCOVERY_URL_PROPERTY)) }
    }
}
