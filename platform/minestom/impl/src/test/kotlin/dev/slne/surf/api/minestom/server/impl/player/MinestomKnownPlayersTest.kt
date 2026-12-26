package dev.slne.surf.api.minestom.server.impl.player

import dev.slne.surf.api.core.server.impl.lookup.LookupKnownPlayers
import io.mockk.every
import io.mockk.mockk
import net.kyori.adventure.audience.Audience
import net.minestom.server.coordinate.Pos
import net.minestom.testing.Env
import net.minestom.testing.EnvTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.*

@EnvTest
class MinestomKnownPlayersTest {

    private val lookup = mockk<LookupKnownPlayers>()
    private val players = MinestomKnownPlayers(lookup)

    @Test
    fun `it lists the online players and finds one by name in another case`(env: Env) {
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
        val viewer = mockk<Audience>()

        assertEquals(listOf(player.username), players.onlineNames(viewer).toList())
        assertEquals(player.uuid, players.uuidOf(player.username.uppercase()))
    }

    @Test
    fun `a name that is not online is asked of the lookup cache`(env: Env) {
        val uuid = UUID.randomUUID()
        every { lookup.uuidOf("jeb_") } returns uuid

        assertEquals(uuid, players.uuidOf("jeb_"))
    }

    @Test
    fun `a UUID is known when online or in the lookup cache`(env: Env) {
        val player = env.createPlayer(env.createFlatInstance(), Pos.ZERO)
        val cached = UUID.randomUUID()
        every { lookup.isKnown(any()) } answers { firstArg<UUID>() == cached }

        assertTrue(players.isKnown(player.uuid))
        assertTrue(players.isKnown(cached))
        assertFalse(players.isKnown(UUID.randomUUID()))
    }
}
