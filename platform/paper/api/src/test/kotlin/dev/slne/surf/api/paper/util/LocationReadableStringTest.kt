package dev.slne.surf.api.paper.util

import io.mockk.every
import io.mockk.mockk
import org.bukkit.Location
import org.bukkit.World
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertEquals

class LocationReadableStringTest {

    private val defaultLocale = Locale.getDefault()
    private val world = mockk<World> { every { name } returns "lobby" }
    private val location = Location(world, 1.5, 64.0, 3.25, 10f, -5f)

    @BeforeEach
    fun useCommaLocale() {
        Locale.setDefault(Locale.GERMANY)
    }

    @AfterEach
    fun restoreLocale() {
        Locale.setDefault(defaultLocale)
    }

    @Test
    fun `coordinates print with a dot whatever the default locale is`() {
        assertEquals("1.50, 64.00, 3.25", location.readableString())
    }

    @Test
    fun `decimals set the precision`() {
        assertEquals("1.5, 64.0, 3.3", location.readableString(decimals = 1))
    }

    @Test
    fun `the world wraps the coordinates`() {
        assertEquals("lobby:(1.50, 64.00, 3.25)", location.readableString(includeWorld = true))
    }

    @Test
    fun `a location without a world prints null`() {
        val worldless = Location(null, 1.5, 64.0, 3.25)

        assertEquals("null:(1.50, 64.00, 3.25)", worldless.readableString(includeWorld = true))
    }

    @Test
    fun `rotation follows the coordinates`() {
        assertEquals(
            "lobby:(1.50, 64.00, 3.25) [10.00, -5.00]",
            location.readableString(includeWorld = true, includeRotation = true),
        )
    }
}
