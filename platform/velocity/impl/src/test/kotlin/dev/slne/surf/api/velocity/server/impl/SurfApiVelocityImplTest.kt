package dev.slne.surf.api.velocity.server.impl

import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.velocity.server.VelocityMain
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertNull

class SurfApiVelocityImplTest {

    private val playerUuid = UUID.fromString("00000000-0000-0000-0000-000000000041")

    @Test
    fun `getPlayer finds no player when the proxy has none with that uuid`() {
        val proxy = mockk<ProxyServer>()
        every { proxy.getPlayer(playerUuid) } returns Optional.empty()
        val main = mockk<VelocityMain>()
        every { main.server } returns proxy
        VelocityMain.instance = main

        assertNull(SurfApiVelocityImpl().getPlayer(playerUuid))
    }
}
