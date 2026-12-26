package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.ManualPlaceholder
import dev.slne.surf.api.paper.placeholder.ManualPlaceholderExpansion
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class SurfPlaceholderHookImplTest {

    private val provider = RecordingProvider()
    private val hook = SurfPlaceholderHookImpl(listOf(provider))

    @Test
    fun `registrations before enable are attached on enable`() = runTest {
        hook.register(definition("early"))
        assertEquals(emptyList<String>(), provider.events)

        hook.onEnable()

        assertEquals(listOf("attach early"), provider.events)
    }

    @Test
    fun `registrations after enable are attached right away`() = runTest {
        hook.onEnable()

        hook.register(definition("late"))

        assertEquals(listOf("attach late"), provider.events)
    }

    @Test
    fun `an expansion reaches every provider`() = runTest {
        val events = ArrayList<String>()
        val hook = SurfPlaceholderHookImpl(
            listOf(RecordingProvider("first", events), RecordingProvider("second", events)),
        )
        hook.onEnable()

        hook.register(definition("both"))
        hook.unregister("both", owner = "owner")

        assertEquals(listOf("attach both", "attach both", "detach both", "detach both"), events)
    }

    @Test
    fun `a rejection by one provider detaches the others and registers nothing`() = runTest {
        val accepting = RecordingProvider("accepting")
        val rejecting = RecordingProvider("rejecting")
        val hook = SurfPlaceholderHookImpl(listOf(accepting, rejecting))
        hook.onEnable()
        rejecting.rejected.add("taken")

        assertFailsWith<IllegalStateException> { hook.register(definition("taken")) }

        assertEquals(listOf("attach taken", "detach taken"), accepting.events)
        assertEquals(emptyList<String>(), rejecting.events)

        rejecting.rejected.clear()
        hook.register(definition("taken"))
    }

    @Test
    fun `a provider that rejected on enable is not detached`() = runTest {
        val accepting = RecordingProvider("accepting")
        val rejecting = RecordingProvider("rejecting")
        val hook = SurfPlaceholderHookImpl(listOf(rejecting, accepting))
        rejecting.rejected.add("taken")
        hook.register(definition("taken"))

        hook.onEnable()
        hook.onDisable()

        assertEquals(emptyList<String>(), rejecting.events)
        assertEquals(listOf("attach taken", "detach taken"), accepting.events)
    }

    @Test
    fun `a linkage error of one provider does not keep the others attached`() = runTest {
        val unlinked = RecordingProvider("unlinked")
        val linked = RecordingProvider("linked")
        val hook = SurfPlaceholderHookImpl(listOf(unlinked, linked))
        hook.onEnable()
        hook.register(definition("gone"))
        unlinked.unloadable.add("gone")

        hook.unregister("gone", owner = "owner")

        assertEquals(listOf("attach gone", "detach gone"), linked.events)
        hook.register(definition("gone"))
    }

    @Test
    fun `expansions register without any provider`() = runTest {
        val hook = SurfPlaceholderHookImpl(emptyList())
        hook.onEnable()

        hook.register(definition("unserved"))

        assertFailsWith<IllegalArgumentException> { hook.register(definition("unserved")) }
    }

    @Test
    fun `duplicate identifiers are rejected ignoring case`() {
        hook.register(definition("taken"))

        assertFailsWith<IllegalArgumentException> { hook.register(definition("TAKEN")) }
    }

    @Test
    fun `unregister ignores other owners`() = runTest {
        hook.onEnable()
        hook.register(definition("owned", owner = "first"))

        hook.unregister("owned", owner = "second")
        hook.unregister("owned", owner = "first")

        assertEquals(listOf("attach owned", "detach owned"), provider.events)
    }

    @Test
    fun `unregistered identifiers can be registered again`() {
        val owner = Any()
        hook.register(definition("again", owner))
        hook.unregister("again", owner)

        hook.register(definition("again"))
    }

    @Test
    fun `disable detaches and forgets every registration`() = runTest {
        hook.onEnable()
        hook.register(definition("first"))
        hook.register(definition("second"))

        hook.onDisable()
        hook.register(definition("first"))

        assertEquals(
            setOf("attach first", "attach second", "detach first", "detach second"),
            provider.events.toSet(),
        )
        assertEquals(4, provider.events.size)
    }

    @Test
    fun `manual expansions resolve through their placeholders`() {
        val expansion = object : ManualPlaceholderExpansion(
            identifier = "manual",
            placeholder = listOf(EchoPlaceholder()),
            author = "author",
            version = "1.0",
        ) {
            override fun parseWithNoParams(player: OfflinePlayer): Component {
                return Component.text("bare")
            }
        }
        val definition = expansion.define()
        val player = mockk<OfflinePlayer>()

        assertEquals(Component.text("[a, b]"), definition.resolve(player, "echo_a_b"))
        assertEquals(Component.text("[a, b]"), definition.resolve(player, "ECHO_a_b"))
        assertEquals(Component.text("[]"), definition.resolve(player, "echo"))
        assertEquals(Component.text("[]"), definition.resolve(player, "echo_"))
        assertEquals(Component.text("bare"), definition.resolve(player, ""))
        assertNull(definition.resolve(player, "unknown"))
        assertNull(definition.resolve(null, "echo"))
        assertNull(definition.resolve(null, ""))
    }

    @Test
    fun `manual expansions register through the hook`() = runTest {
        val expansion = ManualPlaceholderExpansion(
            identifier = "manual",
            placeholder = emptyList(),
            author = "author",
            version = "1.0",
        )
        hook.onEnable()

        hook.register(expansion)
        hook.unregister(expansion)

        assertEquals(listOf("attach manual", "detach manual"), provider.events)
    }

    @Test
    fun `manual expansions reject empty and reserved names`() {
        assertFailsWith<IllegalArgumentException> {
            ManualPlaceholderExpansion("", emptyList(), author = "author", version = "1.0")
        }
        assertFailsWith<IllegalArgumentException> {
            ManualPlaceholderExpansion("a:b", emptyList(), author = "author", version = "1.0")
        }
        assertFailsWith<IllegalArgumentException> { EmptyPlaceholder() }
    }

    @Test
    fun `manual expansions reject names that differ only in case`() {
        assertFailsWith<IllegalArgumentException> {
            ManualPlaceholderExpansion(
                identifier = "manual",
                placeholder = listOf(EchoPlaceholder(), UpperCaseEchoPlaceholder()),
                author = "author",
                version = "1.0",
            )
        }
    }

    private fun definition(identifier: String, owner: Any = "owner"): ExpansionDefinition {
        return ExpansionDefinition(
            identifier = identifier,
            author = "author",
            version = "1.0",
            declared = emptyList(),
            fallback = { _, _ -> null },
            owner = owner,
        )
    }

    private class EchoPlaceholder : ManualPlaceholder("echo") {
        override fun parse(player: OfflinePlayer, args: List<String>): Component {
            return Component.text(args.filter { it.isNotEmpty() }.toString())
        }
    }

    private class UpperCaseEchoPlaceholder : ManualPlaceholder("ECHO") {
        override fun parse(player: OfflinePlayer, args: List<String>): Component? = null
    }

    private class EmptyPlaceholder : ManualPlaceholder("") {
        override fun parse(player: OfflinePlayer, args: List<String>): Component? = null
    }
}
