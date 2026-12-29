package dev.slne.surf.api.command

import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.messages.adventure.plain
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.TranslatableComponent
import kotlin.test.*

class CommandArgumentTypeTest {

    private val context = FakeArgumentContext(argumentInput = "12")

    @Test
    fun `a native type returns the parsed value and knows its syntax key`() = runTest {
        val type = integer()

        assertEquals("brigadier:integer", type.syntax.key)
        assertFalse(type.syntax.isGreedy)
        assertFalse(type.syntax.needsExecutor)
        assertFalse(type.isSuspending)
        assertTrue(type.suggestions.isNativeKept)
        assertEquals(12, type.resolve(context, 12))
    }

    @Test
    fun `a native type creates its Brigadier type only when asked and anew every time`() {
        var created = 0

        val type = nativeArgument("brigadier:string") {
            created++
            StringArgumentType.word()
        }

        assertEquals(0, created)
        type.syntax.createType()
        type.syntax.createType()
        assertEquals(2, created)
    }

    @Test
    fun `map converts the value and leaves the base type unchanged`() = runTest {
        val base = integer()

        val doubled = base.map { it * 2 }

        assertEquals(24, doubled.resolve(context, 12))
        assertEquals(12, base.resolve(context, 12))
        assertFalse(doubled.isSuspending)
    }

    @Test
    fun `parse may suspend and marks the type as suspending`() = runTest {
        val base = integer()

        val labelled = base.parse { number ->
            delay(1)
            "#$number at $argumentInput"
        }

        assertTrue(labelled.isSuspending)
        assertFalse(base.isSuspending)
        assertEquals("#12 at 12", labelled.resolve(context, 12))
    }

    @Test
    fun `filter passes on a value that the predicate accepts`() = runTest {
        val even = integer().filter { it % 2 == 0 }

        assertEquals(12, even.resolve(context, 12))
    }

    @Test
    fun `filter fails with the typed input for a value that the predicate rejects`() = runTest {
        val base = integer()
        val odd = base.filter { it % 2 == 1 }

        val failure = assertFailsWith<CommandSyntaxException> { odd.resolve(context, 12) }

        val message = assertIs<ComponentLike>(failure.rawMessage).asComponent()
        val rejection = message.children().filterIsInstance<TranslatableComponent>().single()
        assertEquals("argument.enum.invalid", rejection.key())
        assertEquals(listOf("12"), rejection.arguments().map { it.asComponent().plain() })
        assertEquals(12, base.resolve(context, 12))
    }

    @Test
    fun `a type built from another keeps its syntax and whether it suspends`() {
        val base = nativeArgument(
            "test:entity",
            isGreedy = true,
            needsExecutor = true,
            type = { StringArgumentType.greedyString() },
        ).parse { it }

        val derivedTypes = listOf(
            base.map { it.length },
            base.parse { it.length },
            base.map { it }.parse { it },
            base.filter { true },
            base.suggests { emptyList() },
            base.suggestsWith {},
            base.alsoSuggests {},
            base.requiresPermission("test.use"),
        )

        for (derived in derivedTypes) {
            assertNotSame<Any>(base, derived)
            assertEquals("test:entity", derived.syntax.key)
            assertTrue(derived.syntax.isGreedy)
            assertTrue(derived.syntax.needsExecutor)
            assertTrue(derived.isSuspending)
        }
    }

    @Test
    fun `requiresPermission adds a permission to a new type`() {
        val base = integer()

        val guarded = base.requiresPermission("test.first").requiresPermission("test.second")

        assertEquals(listOf("test.first", "test.second"), guarded.permissions)
        assertEquals(listOf("test.first", "test.second"), guarded.map { it }.permissions)
        assertEquals(emptyList(), base.permissions)
    }

    @Test
    fun `suggests replaces the native suggestions`() = runTest {
        val base = integer()

        val type = base.suggests { listOf("1", "2") }

        assertFalse(type.suggestions.isNativeKept)
        assertEquals(listOf("1", "2"), suggestionsOf(type))
        assertTrue(base.suggestions.isNativeKept)
        assertEquals(emptyList(), suggestionsOf(base))
    }

    @Test
    fun `suggestsWith replaces what the type already suggests`() = runTest {
        val type = integer()
            .suggests { listOf("1") }
            .suggestsWith { suggest("2", Component.text("two")) }

        assertFalse(type.suggestions.isNativeKept)
        assertEquals(listOf("2"), suggestionsOf(type))
    }

    @Test
    fun `alsoSuggests keeps what the type already suggests`() = runTest {
        val besideNative = integer().alsoSuggests { suggest("1") }
        val besideReplacement = integer()
            .suggests { listOf("1") }
            .alsoSuggests { suggest("2") }

        assertTrue(besideNative.suggestions.isNativeKept)
        assertEquals(listOf("1"), suggestionsOf(besideNative))
        assertFalse(besideReplacement.suggestions.isNativeKept)
        assertEquals(listOf("1", "2"), suggestionsOf(besideReplacement))
    }

    @Test
    fun `suggestsValues converts the values with the format of the type`() = runTest {
        val type = integer()
            .map(format = { "#$it" }, mapper = { it })
            .filter { true }
            .suggestsValues { listOf(1, 2) }

        assertFalse(type.suggestions.isNativeKept)
        assertEquals(listOf("#1", "#2"), suggestionsOf(type))
    }

    @Test
    fun `suggestsValues fails for a type without a format`() {
        val formatted = integer().map(format = { "#$it" }, mapper = { it })
        val unformatted = formatted.map { it + 1 }

        assertFailsWith<IllegalStateException> { unformatted.suggestsValues { listOf(1) } }
        assertFailsWith<IllegalStateException> { integer().suggestsValues { listOf(1) } }
    }

    private fun integer(): CommandArgumentType<Audience, Int> {
        return nativeArgument("brigadier:integer") { IntegerArgumentType.integer() }
    }

    private suspend fun suggestionsOf(type: CommandArgumentType<Audience, *>): List<String> {
        val request = RecordingSuggestionContext()

        for (provider in type.suggestions.providers) {
            provider(request)
        }

        return request.texts
    }
}

internal class FakeArgumentContext(override val argumentInput: String) : ArgumentContext<Audience> {
    override val sender: Audience = Audience.empty()
    override val input: String = "test $argumentInput"
    override val name: String = "value"
    override val brigadier: CommandContext<*>
        get() = throw UnsupportedOperationException()

    override fun hasPermission(permission: String): Boolean = false

    override fun sendReply(message: Component) {
        throw UnsupportedOperationException()
    }

    override fun sendReply(message: Component, toSender: () -> Component) {
        throw UnsupportedOperationException()
    }

    override fun <T> CommandArgument<T>.invoke(): T = throw UnsupportedOperationException()
}

internal class RecordingSuggestionContext : SuggestionContext<Audience> {
    override val sender: Audience = Audience.empty()
    override val input: String = ""
    val texts = ArrayList<String>()

    override suspend fun <T> CommandArgument<T>.invoke(): T = throw UnsupportedOperationException()

    override fun suggest(text: String, tooltip: Component?, offset: Int) {
        texts += text
    }
}
