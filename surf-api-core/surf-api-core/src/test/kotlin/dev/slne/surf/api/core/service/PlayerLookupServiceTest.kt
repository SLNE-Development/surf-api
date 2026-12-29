package dev.slne.surf.api.core.service

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.assertContains
import kotlin.test.assertEquals

/**
 * Sets the host property before [PlayerLookupService] is first used, because the service reads it
 * only once per JVM.
 */
class PlayerLookupServiceTest {

    @Test
    fun `asks the host from the authlib property for a username`() = runTest {
        assertEquals("Notch", PlayerLookupService.getUsername(NOTCH))
        assertContains(requests, "/user/profile/069a79f444e94726a5befca90e38aaf5")
    }

    @Test
    fun `asks the host from the authlib property for a UUID`() = runTest {
        assertEquals(NOTCH, PlayerLookupService.getUuid("Notch"))
        assertContains(requests, "/users/profiles/minecraft/Notch")
    }

    companion object {
        private const val PROPERTY = "minecraft.api.profiles.host"
        private val NOTCH = UUID.fromString("069a79f4-44e9-4726-a5be-fca90e38aaf5")
        private val requests = ConcurrentLinkedQueue<String>()
        private val server =
            HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)

        @JvmStatic
        @BeforeAll
        fun startServer() {
            server.createContext("/") { exchange ->
                requests += exchange.requestURI.path
                val body = """{"id":"069a79f444e94726a5befca90e38aaf5","name":"Notch"}""".toByteArray()
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.use { it.responseBody.write(body) }
            }
            server.start()
            System.setProperty(PROPERTY, "http://localhost:${server.address.port}")
        }

        @JvmStatic
        @AfterAll
        fun stopServer() {
            System.clearProperty(PROPERTY)
            server.stop(0)
        }
    }
}
