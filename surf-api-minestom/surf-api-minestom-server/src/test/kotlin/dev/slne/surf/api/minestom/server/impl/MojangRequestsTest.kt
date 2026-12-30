package dev.slne.surf.api.minestom.server.impl

import dev.slne.surf.api.core.service.MojangHosts
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@OptIn(InternalSurfApi::class)
class MojangRequestsTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://sessionserver.mojang.com",
            "https://api.minecraftservices.com",
            "https://api.mojang.com",
        ]
    )
    fun `sends Mojang requests to the auth server`(mojangHost: String) {
        val hosts = MojangHosts("http://10.0.0.5:8080/minecraft/client")

        assertEquals(
            "http://10.0.0.5:8080/path?a=b",
            MojangRequests.redirect("$mojangHost/path?a=b", hosts),
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://sessionserver.mojang.com/session/minecraft/hasJoined?username=Notch",
            "https://api.minecraftservices.com/minecraft/profile/lookup/name/Notch",
        ]
    )
    fun `keeps Mojang requests without an auth server`(url: String) {
        assertEquals(url, MojangRequests.redirect(url, MojangHosts(null)))
    }

    @Test
    fun `keeps a custom login URL`() {
        val hosts = MojangHosts("http://10.0.0.5:8080/minecraft/client")
        val url = "https://sessionserver.mojang.com.example.org/hasJoined"

        assertEquals(url, MojangRequests.redirect(url, hosts))
    }
}
