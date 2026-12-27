package dev.slne.surf.api.paper.npc

import com.destroystokyo.paper.profile.PlayerProfile
import com.destroystokyo.paper.profile.ProfileProperty
import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.npc.NpcSkin
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import net.kyori.adventure.key.Key
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.NamespacedKey
import org.bukkit.World
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NpcExtensionsTest {

    private val worldKey = Key.key("lobby", "spawn")
    private val world = mockk<World> {
        every { key() } returns NamespacedKey("lobby", "spawn")
    }

    @BeforeEach
    fun mockServer() {
        mockkStatic(Bukkit::class)
        every { Bukkit.getWorld(any<Key>()) } returns null
    }

    @AfterEach
    fun unmockServer() {
        unmockkStatic(Bukkit::class)
    }

    @Test
    fun `a location keeps its position, rotation and world key`() {
        val location = Location(world, 1.5, 64.0, -3.5, 90f, 20f)

        val expected = NpcLocation(worldKey, 1.5, 64.0, -3.5, 90f, 20f)

        assertEquals(expected, location.toNpcLocation())
    }

    @Test
    fun `an NPC location becomes a location in the world with its key`() {
        every { Bukkit.getWorld(worldKey) } returns world

        val location = NpcLocation(worldKey, 1.5, 64.0, -3.5, 90f, 20f).toLocation()

        assertEquals(Location(world, 1.5, 64.0, -3.5, 90f, 20f), location)
    }

    @Test
    fun `an NPC location of a world that is not loaded has no location`() {
        assertNull(NpcLocation(worldKey, 0.0, 0.0, 0.0).toLocation())
    }

    @Test
    fun `the textures of a profile become the skin`() {
        val profile = profile(ProfileProperty("textures", "value", "signature"))

        assertEquals(NpcSkin("value", "signature"), profile.toNpcSkin())
    }

    @Test
    fun `a profile without textures has no skin`() {
        assertNull(profile(ProfileProperty("other", "value")).toNpcSkin())
    }

    private fun profile(property: ProfileProperty): PlayerProfile {
        return mockk {
            every { properties } returns setOf(property)
        }
    }
}
