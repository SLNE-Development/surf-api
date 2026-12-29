package dev.slne.surf.api.core.service

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.NullSource
import org.junit.jupiter.params.provider.ValueSource
import kotlin.test.assertEquals

@OptIn(InternalSurfApi::class)
class MojangHostsTest {

    @ParameterizedTest
    @NullSource
    @ValueSource(
        strings = [
            "https://discovery.minecraftservices.com/minecraft/client",
            "https://discovery-staging.minecraftservices.com/minecraft/client",
        ]
    )
    fun `asks Mojang without an auth server`(discoveryUrl: String?) {
        val hosts = MojangHosts(discoveryUrl)

        assertEquals("https://sessionserver.mojang.com", hosts.session)
        assertEquals("https://api.mojang.com", hosts.profiles)
        assertEquals("https://api.minecraftservices.com", hosts.services)
    }

    @Test
    fun `asks the auth server that serves the discovery document`() {
        val hosts = MojangHosts("http://10.0.0.5:8080/minecraft/client")

        assertEquals("http://10.0.0.5:8080", hosts.session)
        assertEquals("http://10.0.0.5:8080", hosts.profiles)
        assertEquals("http://10.0.0.5:8080", hosts.services)
    }
}
