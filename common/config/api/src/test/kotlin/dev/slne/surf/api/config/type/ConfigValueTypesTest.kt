package dev.slne.surf.api.config.type

import dev.slne.surf.api.config.type.number.DoubleOr
import dev.slne.surf.api.config.type.number.IntOr
import kotlin.test.*
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class ConfigValueTypesTest {

    @Test
    fun `a ConfigDuration equals another one with the same duration`() {
        val parsed = ConfigDuration.parse("60s")
        val built = ConfigDuration(1.minutes)

        assertEquals(built, parsed)
        assertEquals(built.hashCode(), parsed.hashCode())
        assertNotEquals(built, ConfigDuration(2.minutes))
    }

    @Test
    fun `a ConfigDuration built from a duration answers that duration`() {
        val duration = ConfigDuration(90.seconds)

        assertEquals(90.seconds, duration.value)
        assertEquals(90, duration.inWholeSeconds())
    }

    @Test
    fun `DurationOrDisabled of holds the duration`() {
        val enabled = DurationOrDisabled.of(30.seconds)

        assertEquals(30.seconds, enabled.value)
        assertEquals(30.seconds, enabled or 5.seconds)
        assertEquals(enabled, DurationOrDisabled.of(30.seconds))
        assertNotEquals(DurationOrDisabled.DISABLED, enabled)
    }

    @Test
    fun `disableable types answer isEnabled and test`() {
        assertTrue(DurationOrDisabled.of(30.seconds).isEnabled())
        assertFalse(DurationOrDisabled.DISABLED.isEnabled())
        assertTrue(DurationOrDisabled.of(30.seconds).test { duration -> duration > 10.seconds })
        assertFalse(DurationOrDisabled.of(30.seconds).test { duration -> duration > 1.minutes })
        assertFalse(DurationOrDisabled.DISABLED.test { true })

        assertTrue(IntOr.Disabled(4).isEnabled())
        assertFalse(IntOr.Disabled.DISABLED.isEnabled())
        assertTrue(IntOr.Disabled(4).test { number -> number > 3 })
        assertFalse(IntOr.Disabled(4).test { number -> number > 4 })
        assertFalse(IntOr.Disabled.DISABLED.test { true })

        assertTrue(DoubleOr.Disabled(0.5).isEnabled())
        assertFalse(DoubleOr.Disabled.DISABLED.isEnabled())
        assertTrue(DoubleOr.Disabled(0.5).test { number -> number > 0.1 })
        assertFalse(DoubleOr.Disabled(0.5).test { number -> number > 0.5 })
        assertFalse(DoubleOr.Disabled.DISABLED.test { true })
    }

    @Test
    fun `defaulted types answer isDefined`() {
        assertTrue(BooleanOrDefault.FALSE.isDefined())
        assertFalse(BooleanOrDefault.USE_DEFAULT.isDefined())

        assertTrue(StringOrDefault.of("a").isDefined())
        assertFalse(StringOrDefault.USE_DEFAULT.isDefined())

        assertTrue(IntOr.Default(4).isDefined())
        assertFalse(IntOr.Default.USE_DEFAULT.isDefined())

        assertTrue(DoubleOr.Default(0.5).isDefined())
        assertFalse(DoubleOr.Default.USE_DEFAULT.isDefined())
    }

    @Test
    fun `IntOr and DoubleOr are sealed`() {
        assertTrue(IntOr::class.java.isSealed)
        assertTrue(DoubleOr::class.java.isSealed)
    }
}
