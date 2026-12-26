package dev.slne.surf.api.paper.server.placeholder

import dev.slne.surf.api.paper.placeholder.Placeholder
import dev.slne.surf.api.paper.placeholder.PlaceholderExpansion
import dev.slne.surf.api.paper.placeholder.PlaceholderExpansionFallback
import dev.slne.surf.api.paper.placeholder.requirePlaceholderName
import io.mockk.mockk
import net.kyori.adventure.text.Component
import org.bukkit.OfflinePlayer
import org.bukkit.entity.Player
import kotlin.test.*

class PlaceholderExpansionBeansTest {

    private val onlinePlayer = mockk<Player>()
    private val offlinePlayer = mockk<OfflinePlayer>()

    @Test
    fun `offline player method receives every request`() {
        val definition = define(Placeholders())

        assertEquals(text("offline:true"), definition.resolve(offlinePlayer, "offline"))
        assertEquals(text("offline:false"), definition.resolve(null, "offline"))
    }

    @Test
    fun `non-null offline player method resolves only requests with a player`() {
        val definition = define(Placeholders())

        assertEquals(text("present"), definition.resolve(offlinePlayer, "present"))
        assertNull(definition.resolve(null, "present"))
    }

    @Test
    fun `player method resolves only online players`() {
        val definition = define(Placeholders())

        assertEquals(text("online"), definition.resolve(onlinePlayer, "online"))
        assertNull(definition.resolve(offlinePlayer, "online"))
        assertNull(definition.resolve(null, "online"))
    }

    @Test
    fun `only methods that accept a missing player serve requests without one`() {
        val definition = define(Placeholders())

        assertFalse(assertNotNull(definition.placeholder("offline")).requiresPlayer)
        assertTrue(assertNotNull(definition.placeholder("present")).requiresPlayer)
        assertTrue(assertNotNull(definition.placeholder("online")).requiresPlayer)
    }

    @Test
    fun `arguments are the unsplit rest of the request`() {
        val definition = define(Placeholders())

        assertEquals(text("args:a_b_c"), definition.resolve(onlinePlayer, "args_a_b_c"))
        assertEquals(text("args:"), definition.resolve(onlinePlayer, "args"))
    }

    @Test
    fun `placeholder names match ignoring case`() {
        val definition = define(Placeholders())

        assertEquals(text("args:A"), definition.resolve(onlinePlayer, "ARGS_A"))
    }

    @Test
    fun `empty and unknown requests go to the fallback`() {
        val definition = define(Placeholders())

        assertEquals(text("fallback:"), definition.resolve(offlinePlayer, ""))
        assertEquals(text("fallback:missing_x"), definition.resolve(offlinePlayer, "missing_x"))
    }

    @Test
    fun `requests without a fallback resolve to null`() {
        val definition = define(SeparatePlaceholders()) { ExternalPlaceholders() }

        assertNull(definition.resolve(offlinePlayer, ""))
        assertNull(definition.resolve(offlinePlayer, "missing"))
    }

    @Test
    fun `placeholder classes contribute their methods`() {
        val external = ExternalPlaceholders()
        val definition = define(SeparatePlaceholders()) { type ->
            assertSame(ExternalPlaceholders::class.java, type)
            external
        }

        assertEquals(text("external"), definition.resolve(offlinePlayer, "external"))
    }

    @Test
    fun `kotlin objects contribute their instance without instanceOf`() {
        val definition = define(ObjectSource()) { type -> fail("instanceOf called for $type") }

        assertEquals(text("object"), definition.resolve(offlinePlayer, "object"))
    }

    @Test
    fun `blank author and version use the plugin's`() {
        val bean = SeparatePlaceholders()
        val definition = define(bean) { ExternalPlaceholders() }

        assertEquals("plugin-author", definition.author)
        assertEquals("1.0", definition.version)
        assertSame(bean, definition.owner)
    }

    @Test
    fun `declared author and version win`() {
        val definition = define(Placeholders())

        assertEquals("someone", definition.author)
        assertEquals("2.0", definition.version)
    }

    @Test
    fun `duplicate placeholder names are rejected ignoring case`() {
        assertFailsWith<IllegalArgumentException> { define(DuplicatePlaceholders()) }
    }

    @Test
    fun `reserved characters in placeholder names are rejected`() {
        assertFailsWith<IllegalArgumentException> { define(ReservedName()) }
    }

    @Test
    fun `reserved characters in the identifier are rejected`() {
        assertFailsWith<IllegalArgumentException> { define(ReservedIdentifier()) }
    }

    @Test
    fun `characters that a provider reserves are rejected`() {
        val names = listOf("a%b", "a{b", "a}b", "a_b", "a b", "a:b", "a<b", "a>b", "a.b", "ä")

        for (name in names) {
            assertFailsWith<IllegalArgumentException> { requirePlaceholderName(name, "Name") }
        }
        requirePlaceholderName("Top-10", "Name")
    }

    @Test
    fun `empty identifiers and placeholder names are rejected`() {
        assertFailsWith<IllegalArgumentException> { define(EmptyIdentifier()) }
        assertFailsWith<IllegalArgumentException> { define(EmptyName()) }
    }

    @Test
    fun `invalid signatures are rejected`() {
        assertFailsWith<IllegalArgumentException> { define(WrongPlayerType()) }
        assertFailsWith<IllegalArgumentException> { define(WrongReturnType()) }
        assertFailsWith<IllegalArgumentException> { define(TextReturnType()) }
        assertFailsWith<IllegalArgumentException> { define(WrongArgumentType()) }
    }

    private fun text(content: String): Component = Component.text(content)

    private fun define(
        bean: Any,
        instanceOf: (Class<*>) -> Any = { error("No placeholder classes expected") },
    ): ExpansionDefinition {
        return PlaceholderExpansionBeans.define(
            bean = bean,
            annotation = bean.javaClass.getAnnotation(PlaceholderExpansion::class.java),
            defaultAuthor = "plugin-author",
            defaultVersion = "1.0",
            instanceOf = instanceOf,
        )
    }

    @PlaceholderExpansion("test", author = "someone", version = "2.0")
    class Placeholders : PlaceholderExpansionFallback {

        @Placeholder("offline")
        fun offline(player: OfflinePlayer?): Component = Component.text("offline:${player != null}")

        @Placeholder("present")
        fun present(player: OfflinePlayer): Component = Component.text("present")

        @Placeholder("online")
        fun online(player: Player): Component = Component.text("online")

        @Placeholder("args")
        fun args(player: Player, args: String): Component = Component.text("args:$args")

        override fun onRequest(player: OfflinePlayer?, params: String): Component {
            return Component.text("fallback:$params")
        }
    }

    @PlaceholderExpansion("separate", placeholders = [ExternalPlaceholders::class])
    class SeparatePlaceholders

    @PlaceholderExpansion("objectsource", placeholders = [ObjectPlaceholders::class])
    class ObjectSource

    object ObjectPlaceholders {

        @Placeholder("object")
        fun value(player: OfflinePlayer?): Component = Component.text("object")
    }

    class ExternalPlaceholders {

        @Placeholder("external")
        fun external(player: OfflinePlayer?): Component = Component.text("external")
    }

    @PlaceholderExpansion("duplicate")
    class DuplicatePlaceholders {

        @Placeholder("same")
        fun first(player: OfflinePlayer?): Component? = null

        @Placeholder("Same")
        fun second(player: OfflinePlayer?): Component? = null
    }

    @PlaceholderExpansion("reserved")
    class ReservedName {

        @Placeholder("with_underscore")
        fun value(player: OfflinePlayer?): Component? = null
    }

    @PlaceholderExpansion("with_underscore")
    class ReservedIdentifier

    @PlaceholderExpansion("")
    class EmptyIdentifier

    @PlaceholderExpansion("emptyname")
    class EmptyName {

        @Placeholder("")
        fun value(player: OfflinePlayer?): Component? = null
    }

    @PlaceholderExpansion("wrongplayer")
    class WrongPlayerType {

        @Placeholder("value")
        fun value(player: String): Component? = null
    }

    @PlaceholderExpansion("wrongreturn")
    class WrongReturnType {

        @Placeholder("value")
        fun value(player: OfflinePlayer?): Int = 0
    }

    @PlaceholderExpansion("textreturn")
    class TextReturnType {

        @Placeholder("value")
        fun value(player: OfflinePlayer?): String? = null
    }

    @PlaceholderExpansion("wrongargs")
    class WrongArgumentType {

        @Placeholder("value")
        fun value(player: OfflinePlayer?, args: Int): Component? = null
    }
}
