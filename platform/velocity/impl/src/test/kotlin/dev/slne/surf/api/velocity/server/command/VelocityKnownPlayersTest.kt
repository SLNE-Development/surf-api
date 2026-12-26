package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.proxy.Player
import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.core.server.impl.lookup.LookupKnownPlayers
import dev.slne.surf.api.velocity.server.VelocityMain
import io.mockk.every
import io.mockk.mockk
import net.kyori.adventure.audience.Audience
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VelocityKnownPlayersTest {

    private val uuid = UUID.randomUUID()
    private val online = mockk<Player> {
        every { username } returns "Notch"
        every { uniqueId } returns uuid
    }
    private val lookup = mockk<LookupKnownPlayers>()
    private val players = VelocityKnownPlayers(lookup)

    private val proxy = mockk<ProxyServer> {
        every { allPlayers } returns listOf(online)
        every { getPlayer("nOtCh") } returns Optional.of(online)
        every { getPlayer("jeb_") } returns Optional.empty()
    }

    init {
        val main = mockk<VelocityMain>()
        every { main.server } returns proxy
        VelocityMain.instance = main
    }

    @Test
    fun `it lists the online players of the proxy and finds one by name`() {
        assertEquals(listOf("Notch"), players.onlineNames(mockk<Audience>()).toList())
        assertEquals(uuid, players.uuidOf("nOtCh"))
    }

    @Test
    fun `a name that is not online is asked of the lookup cache`() {
        val cached = UUID.randomUUID()
        every { lookup.uuidOf("jeb_") } returns cached
        every { lookup.cachedNames() } returns listOf("jeb_")

        assertEquals(cached, players.uuidOf("jeb_"))
        assertEquals(listOf("jeb_"), players.cachedNames().toList())
    }

    @Test
    fun `a UUID is known when online or in the lookup cache`() {
        val cached = UUID.randomUUID()
        every { proxy.getPlayer(any<UUID>()) } returns Optional.empty()
        every { proxy.getPlayer(uuid) } returns Optional.of(online)
        every { lookup.isKnown(any()) } answers { firstArg<UUID>() == cached }

        assertTrue(players.isKnown(uuid))
        assertTrue(players.isKnown(cached))
        assertFalse(players.isKnown(UUID.randomUUID()))
    }
}
