package dev.slne.surf.api.standalone.impl

import com.github.retrooper.packetevents.wrapper.PacketWrapper
import dev.slne.surf.api.core.extensions.sendPacket
import dev.slne.surf.api.standalone.SurfApiStandaloneBootstrap
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.assertDoesNotThrow
import java.util.*
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertNull

class SurfStandaloneApiImplTest {

    private val playerUuid = UUID.fromString("00000000-0000-0000-0000-000000000041")

    @AfterTest
    fun shutDown() = runTest {
        SurfApiStandaloneBootstrap.shutdown()
    }

    @Test
    fun `getPlayer finds no player because a standalone process has none`() {
        assertNull(SurfStandaloneApiImpl().getPlayer(playerUuid))
    }

    @Test
    fun `sendPacket by uuid does nothing because no player is online`() = runTest {
        SurfApiStandaloneBootstrap.bootstrap()
        val packet = mockk<PacketWrapper<*>>(relaxed = true)

        assertDoesNotThrow { packet.sendPacket(playerUuid) }
    }
}
