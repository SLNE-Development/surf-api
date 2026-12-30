package dev.slne.surf.api.minestom.server.impl.mixin

import com.sun.net.httpserver.HttpServer
import dev.slne.surf.api.core.service.MojangHosts
import dev.slne.surf.api.minestom.server.impl.MojangRequests
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.utils.mojang.MojangUtils
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue

@OptIn(InternalSurfApi::class)
class MojangUtilsMixinTest {

    @Test
    fun `asks the auth server for a profile`() {
        assertEquals("Notch", MojangUtils.fromUuid(NOTCH)?.get("name")?.asString)
        assertTrue("/session/minecraft/profile/$NOTCH?unsigned=false" in requests)
    }

    @Test
    fun `asks the auth server for a name`() {
        assertEquals("Notch", MojangUtils.fromUsername("Notch")?.get("name")?.asString)
        assertTrue("/minecraft/profile/lookup/name/Notch" in requests)
    }

    @Test
    fun `asks the auth server to verify a login`() {
        val profile = MojangUtils.authenticateSession("Notch", "1a2b", null)

        assertEquals("Notch", profile.get("name").asString)
        assertTrue("/session/minecraft/hasJoined?username=Notch&serverId=1a2b" in requests)
    }

    @Test
    fun `finds nothing for an unknown name`() {
        assertNull(MojangUtils.fromUsername("Unknown"))
    }

    companion object {
        private val NOTCH = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")
        private const val NOTCH_PROFILE =
            """{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}"""
        private const val UNKNOWN_PLAYER =
            """{"errorMessage":"Couldn't find any profile with name Unknown"}"""
        private val requests = ConcurrentLinkedQueue<String>()
        private val server =
            HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

        @JvmStatic
        @BeforeAll
        fun startServer() {
            server.createContext("/") { exchange ->
                requests += exchange.requestURI.toString()
                val isUnknown = exchange.requestURI.path.endsWith("/Unknown")
                val status = if (isUnknown) 404 else 200
                val body = if (isUnknown) UNKNOWN_PLAYER else NOTCH_PROFILE

                exchange.use {
                    exchange.sendResponseHeaders(status, body.length.toLong())
                    exchange.responseBody.write(body.toByteArray())
                }
            }
            server.start()
            MojangRequests.hosts =
                MojangHosts("http://localhost:${server.address.port}/minecraft/client")
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            MojangRequests.hosts = MojangHosts.current
            server.stop(0)
        }
    }
}
