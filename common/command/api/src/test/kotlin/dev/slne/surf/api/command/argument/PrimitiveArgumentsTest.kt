package dev.slne.surf.api.command.argument

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.suggestsValues
import kotlinx.coroutines.test.runTest
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PrimitiveArgumentsTest {

    @Test
    fun `boolean reads true and false only`() = runTest {
        assertEquals(true, boolean().read("true"))
        assertEquals(false, boolean().read("false"))
        assertFailsWith<CommandSyntaxException> { boolean().read("TRUE") }
        assertFailsWith<CommandSyntaxException> { boolean().read("yes") }
    }

    @Test
    fun `integer reads a number within its bounds`() = runTest {
        val dice = integer(min = 1, max = 6)

        assertEquals(1, dice.read("1"))
        assertEquals(6, dice.read("6"))
        assertEquals(Int.MIN_VALUE, integer().read("-2147483648"))
        assertFailsWith<CommandSyntaxException> { dice.read("0") }
        assertFailsWith<CommandSyntaxException> { dice.read("7") }
        assertFailsWith<CommandSyntaxException> { dice.read("2.5") }
        assertFailsWith<CommandSyntaxException> { integer().read("2147483648") }
    }

    @Test
    fun `long reads a number within its bounds`() = runTest {
        val amount = long(min = 0, max = 10_000_000_000)

        assertEquals(10_000_000_000, amount.read("10000000000"))
        assertEquals(0, amount.read("0"))
        assertEquals(Long.MAX_VALUE, long().read("9223372036854775807"))
        assertFailsWith<CommandSyntaxException> { amount.read("-1") }
        assertFailsWith<CommandSyntaxException> { amount.read("10000000001") }
        assertFailsWith<CommandSyntaxException> { long().read("9223372036854775808") }
    }

    @Test
    fun `float reads a decimal number within its bounds`() = runTest {
        val angle = float(min = -180f, max = 180f)

        assertEquals(1.5f, angle.read("1.5"))
        assertEquals(-180f, angle.read("-180"))
        assertFailsWith<CommandSyntaxException> { angle.read("180.5") }
        assertFailsWith<CommandSyntaxException> { angle.read("north") }
    }

    @Test
    fun `double reads a decimal number within its bounds`() = runTest {
        val share = double(min = 0.0, max = 1.0)

        assertEquals(0.25, share.read("0.25"))
        assertEquals(1.0, share.read("1"))
        assertFailsWith<CommandSyntaxException> { share.read("1.01") }
        assertFailsWith<CommandSyntaxException> { share.read("half") }
    }

    @Test
    fun `bounds in the wrong order are a mistake of the caller`() {
        assertFailsWith<IllegalArgumentException> { integer(min = 2, max = 1) }
        assertFailsWith<IllegalArgumentException> { long(min = 2, max = 1) }
        assertFailsWith<IllegalArgumentException> { float(min = 2f, max = 1f) }
        assertFailsWith<IllegalArgumentException> { float(max = Float.NaN) }
        assertFailsWith<IllegalArgumentException> { double(min = Double.NaN) }
    }

    @Test
    fun `uuid reads the dashed form in either case`() = runTest {
        val id = UUID.fromString("550e8400-e29b-41d4-a716-446655440000")

        assertEquals(id, uuid().read("550e8400-e29b-41d4-a716-446655440000"))
        assertEquals(id, uuid().read("550E8400-E29B-41D4-A716-446655440000"))
    }

    @Test
    fun `uuid rejects any other text`() = runTest {
        val wrong = listOf(
            "Notch",
            "550e8400e29b41d4a716446655440000",
            "550e8400-e29b-41d4-a716-44665544000",
            "550e8400-e29b-41d4-a716-4466554400000",
            "1-2-3-4-5",
        )

        for (text in wrong) {
            assertEquals("argument.uuid.invalid()", uuid().failureFor(text), text)
        }
    }

    @Test
    fun `suggested values are written so that the argument reads them again`() = runTest {
        val id = UUID.randomUUID()

        assertEquals(listOf("true"), boolean().suggestsValues { listOf(true) }.suggestionsFor(""))
        assertEquals(listOf("7"), integer().suggestsValues { listOf(7) }.suggestionsFor(""))
        assertEquals(listOf("7"), long().suggestsValues { listOf(7L) }.suggestionsFor(""))
        assertEquals(
            listOf("10000000000"),
            float().suggestsValues { listOf(1.0E10f) }.suggestionsFor(""),
        )
        assertEquals(
            listOf("0.00001"),
            double().suggestsValues { listOf(1.0E-5) }.suggestionsFor(""),
        )
        assertEquals(listOf("$id"), uuid().suggestsValues { listOf(id) }.suggestionsFor(""))
    }
}
