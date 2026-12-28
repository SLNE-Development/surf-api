package dev.slne.surf.api.velocity.server

import com.velocitypowered.api.proxy.ProxyServer
import com.velocitypowered.api.util.ProxyVersion
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import org.junit.jupiter.api.Test
import org.slf4j.Logger
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VelocityCtdRequirementTest {

    private val server = mockk<ProxyServer>(relaxed = true)
    private val logger = mockk<Logger>(relaxed = true)

    @Test
    fun `Velocity-CTD keeps running`() {
        every { server.pluginManager.isLoaded("velocityctd") } returns true

        assertTrue(isVelocityCtdOrShutDownProxy(server, logger))

        verify(exactly = 0) { server.shutdown() }
        verify(exactly = 0) { logger.error(any<String>()) }
    }

    @Test
    fun `another proxy is shut down with a message that names it`() {
        every { server.pluginManager.isLoaded("velocityctd") } returns false
        every { server.version } returns ProxyVersion("Velocity", "PaperMC", "4.3.1-b45")
        val message = slot<String>()

        assertFalse(isVelocityCtdOrShutDownProxy(server, logger))

        verify(exactly = 1) { server.shutdown() }
        verify(exactly = 1) { logger.error(capture(message)) }
        assertContains(message.captured, "Velocity-CTD")
        assertContains(message.captured, "Velocity 4.3.1-b45")
        assertContains(message.captured, "platform/velocity/VELOCITY-CTD.md")
    }
}
