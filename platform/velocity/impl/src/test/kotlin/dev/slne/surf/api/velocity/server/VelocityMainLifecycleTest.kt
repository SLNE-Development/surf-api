package dev.slne.surf.api.velocity.server

import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent
import com.velocitypowered.api.proxy.ProxyServer
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.slf4j.Logger
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VelocityMainLifecycleTest {

    private val server = mockk<ProxyServer>(relaxed = true)
    private val logger = mockk<Logger>(relaxed = true)

    @Test
    fun `surf-api disables its plugins before LuckPerms handles ProxyShutdownEvent`() {
        val surfPriority = handlerPriority<ProxyShutdownEvent>()

        assertTrue(
            surfPriority > LAST_PRIORITY,
            "surf-api disables the surf plugins at priority $surfPriority, which Velocity runs " +
                "after LuckPerms' disable handler at priority $LAST_PRIORITY",
        )
    }

    @Test
    fun `surf-api handlers still surround the handlers of plugins at the normal order`() {
        assertTrue(handlerPriority<ProxyInitializeEvent>() > NORMAL_PRIORITY)
        assertTrue(handlerPriority<ProxyShutdownEvent>() < NORMAL_PRIORITY)
    }

    @Test
    fun `a completed enable leaves the proxy running`() = runBlocking {
        val isEnabled = enableOrShutDownProxy(server, logger) {}

        assertTrue(isEnabled)
        verify(exactly = 0) { server.shutdown() }
    }

    @Test
    fun `a failed enable shuts the proxy down`() = runBlocking {
        val failure = IllegalStateException("LuckPerms is not running")

        val isEnabled = enableOrShutDownProxy(server, logger) { throw failure }

        assertFalse(isEnabled)
        verify(exactly = 1) { server.shutdown() }
        verify(exactly = 1) { logger.error(any<String>(), failure) }
    }

    private inline fun <reified E : Any> handlerPriority(): Short {
        val handler = VelocityMain::class.java.declaredMethods
            .single { method ->
                method.getAnnotation(Subscribe::class.java) != null &&
                    method.parameterTypes.firstOrNull() == E::class.java
            }

        return handler.getAnnotation(Subscribe::class.java).priority
    }

    private companion object {
        const val NORMAL_PRIORITY: Short = 0
        const val LAST_PRIORITY: Short = (Short.MIN_VALUE + 1).toShort()
    }
}
