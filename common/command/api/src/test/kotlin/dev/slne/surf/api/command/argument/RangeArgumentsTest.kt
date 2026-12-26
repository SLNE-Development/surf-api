package dev.slne.surf.api.command.argument

import dev.slne.surf.api.command.suggestsValues
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class RangeArgumentsTest {

    @Test
    fun `integerRange reads both bounds, one bound or one number`() = runTest {
        val type = integerRange()

        assertEquals(1..5, type.read("1..5"))
        assertEquals(-5..-5, type.read("-5"))
        assertEquals(3..3, type.read("3..3"))
        assertEquals(Int.MIN_VALUE..5, type.read("..5"))
        assertEquals(5..Int.MAX_VALUE, type.read("5.."))
        assertEquals(Int.MIN_VALUE..Int.MAX_VALUE, type.read("-2147483648..2147483647"))
    }

    @Test
    fun `integerRange names what is wrong with a text that is no range`() = runTest {
        val unreadableBounds = mapOf(
            "a..5" to "a",
            "1..b" to "b",
            "1.5..2" to "1.5",
            "1...5" to ".5",
            "2147483648" to "2147483648",
        )

        for ((text, bound) in unreadableBounds) {
            assertEquals("parsing.int.invalid($bound)", integerRange().failureFor(text), text)
        }
        assertEquals("argument.range.empty()", integerRange().failureFor(".."))
        assertEquals("argument.range.swapped()", integerRange().failureFor("5..1"))
    }

    @Test
    fun `doubleRange reads both bounds, one bound or one number`() = runTest {
        val type = doubleRange()

        assertEquals(0.5..2.0, type.read("0.5..2"))
        assertEquals(1.5..1.5, type.read("1.5"))
        assertEquals(-Double.MAX_VALUE..-0.5, type.read("..-.5"))
        assertEquals(2.0..Double.MAX_VALUE, type.read("2.."))
    }

    @Test
    fun `doubleRange names what is wrong with a text that is no range`() = runTest {
        val unreadableBounds = mapOf(
            "NaN" to "NaN",
            "Infinity.." to "Infinity",
            "1e3" to "1e3",
            "1d..2" to "1d",
            "1.2.3" to "1.2.3",
            "9".repeat(400) to "9".repeat(400),
        )

        for ((text, bound) in unreadableBounds) {
            assertEquals("parsing.double.invalid($bound)", doubleRange().failureFor(text), text)
        }
        assertEquals("argument.range.empty()", doubleRange().failureFor(".."))
        assertEquals("argument.range.swapped()", doubleRange().failureFor("1..0.5"))
    }

    @Test
    fun `suggested ranges are written so that the argument reads them again`() = runTest {
        val integers = integerRange()
            .suggestsValues { listOf(1..5, 3..3) }
            .suggestionsFor("")
        val doubles = doubleRange()
            .suggestsValues { listOf(1.0E-5..2.5) }
            .suggestionsFor("")

        assertEquals(listOf("1..5", "3"), integers)
        assertEquals(listOf("0.00001..2.5"), doubles)
    }
}
