package dev.slne.surf.api.paper.server.command

import dev.slne.surf.api.core.server.impl.lookup.LookupKnownPlayers
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsUserCacheBridge
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.kyori.adventure.audience.Audience
import org.bukkit.Server
import org.bukkit.entity.Player
import java.util.*
import kotlin.test.*

class PaperKnownPlayersTest {

    private val shown = playerNamed("Shown")
    private val hidden = playerNamed("Hidden")
    private val server = mockk<Server> {
        every { onlinePlayers } returns listOf(shown, hidden)
    }
    private val userCache = mockk<SurfPaperNmsUserCacheBridge>()
    private val lookup = mockk<LookupKnownPlayers>()
    private val players = PaperKnownPlayers(server, userCache, lookup)

    @Test
    fun `a player that the sender cannot see is not listed as online`() {
        val viewer = mockk<Player> {
            every { canSee(shown) } returns true
            every { canSee(hidden) } returns false
        }

        assertEquals(listOf("Shown"), players.onlineNames(viewer).toList())
    }

    @Test
    fun `a sender that is no player sees every online player`() {
        val console = mockk<Audience>()

        assertEquals(listOf("Shown", "Hidden"), players.onlineNames(console).toList())
    }

    @Test
    fun `an online player is found ignoring case without a cache`() {
        val uuid = UUID.randomUUID()
        every { shown.uniqueId } returns uuid

        assertEquals(uuid, players.uuidOf("shown"))
        verify(exactly = 0) { userCache.uuidOf(any()) }
        verify(exactly = 0) { lookup.uuidOf(any()) }
    }

    @Test
    fun `a player of the user cache is found without the lookup cache`() {
        val uuid = UUID.randomUUID()
        every { userCache.uuidOf("notch") } returns uuid

        assertEquals(uuid, players.uuidOf("notch"))
        verify(exactly = 0) { lookup.uuidOf(any()) }
    }

    @Test
    fun `a name the user cache does not hold is asked of the lookup cache`() {
        val uuid = UUID.randomUUID()
        every { userCache.uuidOf("Notch") } returns null
        every { lookup.uuidOf("Notch") } returns uuid

        assertEquals(uuid, players.uuidOf("Notch"))
    }

    @Test
    fun `a name that nothing holds is no player`() {
        every { userCache.uuidOf("Notch") } returns null
        every { lookup.uuidOf("Notch") } returns null

        assertNull(players.uuidOf("Notch"))
    }

    @Test
    fun `cached names come from the user cache and the lookup cache`() {
        every { userCache.cachedNames() } returns listOf("Notch")
        every { lookup.cachedNames() } returns listOf("jeb_")

        assertEquals(listOf("Notch", "jeb_"), players.cachedNames().toList())
    }

    @Test
    fun `a UUID is known when online or in one of the caches`() {
        val online = UUID.randomUUID()
        val inUserCache = UUID.randomUUID()
        val lookedUp = UUID.randomUUID()
        every { shown.uniqueId } returns online
        every { hidden.uniqueId } returns UUID.randomUUID()
        every { userCache.contains(any()) } answers { firstArg<UUID>() == inUserCache }
        every { lookup.isKnown(any()) } answers { firstArg<UUID>() == lookedUp }

        assertTrue(players.isKnown(online))
        assertTrue(players.isKnown(inUserCache))
        assertTrue(players.isKnown(lookedUp))
        assertFalse(players.isKnown(UUID.randomUUID()))
    }

    private fun playerNamed(playerName: String): Player {
        return mockk {
            every { name } returns playerName
        }
    }
}
