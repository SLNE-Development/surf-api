package dev.slne.surf.api.messages.minimessage

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.ComponentIteratorType
import net.kyori.adventure.text.KeybindComponent
import net.kyori.adventure.text.TextComponent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import kotlin.test.Test
import kotlin.test.assertEquals

class SmallTagTest {

    @Test
    fun `small converts the wrapped text to small caps`() {
        val component = miniMessage.deserialize("<small>abc</small>")

        assertEquals("ᴀʙᴄ", plain(component))
    }

    @Test
    fun `small folds capitals into small caps`() {
        val component = miniMessage.deserialize("<small>Abc</small>")

        assertEquals("ᴀʙᴄ", plain(component))
    }

    @Test
    fun `small converts nested text and keeps its styling`() {
        val component = miniMessage.deserialize("<small>abc<red>def</red></small>")

        val nested = parts(component)
            .filterIsInstance<TextComponent>()
            .single { part -> part.content() == "ᴅᴇғ" }

        assertEquals("ᴀʙᴄᴅᴇғ", plain(component))
        assertEquals(NamedTextColor.RED, nested.color())
    }

    @Test
    fun `small keeps a non-text component instead of emptying it`() {
        val component = miniMessage.deserialize("<small><key:key.jump></small>")

        val keybinds = parts(component).filterIsInstance<KeybindComponent>()

        assertEquals(listOf("key.jump"), keybinds.map { keybind -> keybind.keybind() })
    }

    private fun plain(component: Component): String {
        return PlainTextComponentSerializer.plainText().serialize(component)
    }

    private fun parts(component: Component): List<Component> {
        return component.iterable(ComponentIteratorType.DEPTH_FIRST).toList()
    }
}
