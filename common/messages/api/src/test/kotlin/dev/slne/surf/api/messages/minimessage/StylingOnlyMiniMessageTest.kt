package dev.slne.surf.api.messages.minimessage

import dev.slne.surf.api.messages.Colors
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentIteratorType
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.*

class StylingOnlyMiniMessageTest {
    @Test
    fun `the full parser still resolves click, hover and insertion tags`() {
        val click = miniMessage.deserialize("<click:run_command:/op me>x</click>")
        val hover = miniMessage.deserialize("<hover:show_text:'y'>x</hover>")
        val insertion = miniMessage.deserialize("<insert:y>x</insert>")

        assertTrue(parts(click).any { part -> part.clickEvent() != null })
        assertTrue(parts(hover).any { part -> part.hoverEvent() != null })
        assertTrue(parts(insertion).any { part -> part.insertion() != null })
    }

    @Test
    fun `the full parser still resolves the surf color tags and the prefix tag`() {
        val colored = miniMessage.deserialize("<primary>x</primary>")
        val prefixed = miniMessage.deserialize("<prefix:info>x")

        assertTrue(parts(colored).any { part -> part.color() == Colors.PRIMARY })
        assertTrue(plain(prefixed).endsWith("x"))
        assertNotEquals("x", plain(prefixed))
    }

    @Test
    fun `the styling preset leaves click, hover and insertion tags as literal text`() {
        val inputs = listOf(
            "<click:run_command:/op me>x</click>",
            "<hover:show_text:'y'>x</hover>",
            "<insert:y>x</insert>",
            "<hover:show_text:'<click:run_command:/op me>y'>x</hover>",
        )

        for (input in inputs) {
            val component = stylingOnlyMiniMessage.deserialize(input)

            assertEquals(input, plain(component))
            assertTrue(parts(component).all { part -> part.clickEvent() == null })
            assertTrue(parts(component).all { part -> part.hoverEvent() == null })
            assertTrue(parts(component).all { part -> part.insertion() == null })
        }
    }

    @Test
    fun `the styling preset resolves colors and decorations`() {
        val component = stylingOnlyMiniMessage.deserialize("<red><bold>x</bold></red>")
        val styled = parts(component)

        assertEquals("x", plain(component))
        assertTrue(styled.any { part -> part.color() == NamedTextColor.RED })
        assertTrue(styled.any { part -> part.hasDecoration(TextDecoration.BOLD) })
    }

    @Test
    fun `the styling preset resolves the surf color tags and small`() {
        val colored = stylingOnlyMiniMessage.deserialize("<primary>x</primary>")
        val small = stylingOnlyMiniMessage.deserialize("<small>abc</small>")

        assertTrue(parts(colored).any { part -> part.color() == Colors.PRIMARY })
        assertEquals("x", plain(colored))
        assertEquals("ᴀʙᴄ", plain(small))
    }

    @Test
    fun `the styling preset leaves the prefix tag as literal text`() {
        val component = stylingOnlyMiniMessage.deserialize("<prefix>x")

        assertEquals("<prefix>x", plain(component))
        assertNull(component.color())
    }

    private fun plain(component: Component): String {
        return PlainTextComponentSerializer.plainText().serialize(component)
    }

    private fun parts(component: Component): List<Component> {
        return component.iterable(ComponentIteratorType.DEPTH_FIRST).toList()
    }
}
