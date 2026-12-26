package dev.slne.surf.api.command.argument

import dev.slne.surf.api.command.suggestsValues
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration

class DurationArgumentTest {

    @Test
    fun `duration adds up its amounts`() = runTest {
        val type = duration()

        assertEquals(iso("PT30S"), type.read("30s"))
        assertEquals(iso("P1DT12H"), type.read("1d12h"))
        assertEquals(iso("P15DT3H4M5S"), type.read("2w1d3h4m5s"))
        assertEquals(iso("PT1H30M"), type.read("90M"))
        assertEquals(Duration.ZERO, type.read("0s"))
    }

    @Test
    fun `duration rejects a text that is no duration`() = runTest {
        val wrong = listOf(
            "30",
            "s",
            "1x",
            "1.5h",
            "-1s",
            "1h1d",
            "1s1s",
            "99999999999999999999s",
            "9999999999999999w",
        )

        for (text in wrong) {
            assertEquals("argument.enum.invalid($text)", duration().failureFor(text), text)
        }
    }

    @Test
    fun `duration offers units after a number`() = runTest {
        val type = duration()

        assertEquals(listOf("30w", "30d", "30h", "30m", "30s"), type.suggestionsFor("30"))
        assertEquals(listOf("1d2h", "1d2m", "1d2s"), type.suggestionsFor("1d2"))
        assertEquals(emptyList(), type.suggestionsFor(""))
        assertEquals(emptyList(), type.suggestionsFor("1d"))
        assertEquals(emptyList(), type.suggestionsFor("x1"))
        assertEquals(emptyList(), type.suggestionsFor("1s2"))
    }

    @Test
    fun `suggested durations are written with their largest units`() = runTest {
        val suggestions = duration()
            .suggestsValues { listOf(iso("P9DT1M"), Duration.ZERO, iso("PT36H")) }
            .suggestionsFor("")

        assertEquals(listOf("1w2d1m", "0s", "1d12h"), suggestions)
    }

    private fun iso(text: String): Duration = Duration.parseIsoString(text)
}
