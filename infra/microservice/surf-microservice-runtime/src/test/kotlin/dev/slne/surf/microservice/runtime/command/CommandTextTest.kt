package dev.slne.surf.microservice.runtime.command

import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.serializer.ansi.ANSIComponentSerializer
import net.kyori.adventure.translation.GlobalTranslator
import net.kyori.adventure.translation.TranslationStore
import net.kyori.ansi.ColorLevel
import java.text.MessageFormat
import java.util.*
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class CommandTextTest {
    private val colors = ANSIComponentSerializer.builder()
        .colorLevel(ColorLevel.INDEXED_256)
        .build()

    @Test
    fun `a failure of the dsl reads as english with the typed text`() {
        val message = Component.translatable("argument.enum.invalid", Component.text("typed"))

        val text = CommandText.render(message, colors = null)

        assertEquals("Invalid value \"typed\"", text)
    }

    @Test
    fun `a translation that a service adds to the global translator is used`() {
        val translations = TranslationStore.messageFormat(Key.key("punish", "messages"))
        translations.register("punish.banned", Locale.US, MessageFormat("{0} is banned"))
        GlobalTranslator.translator().addSource(translations)

        try {
            val message = Component.translatable("punish.banned", Component.text("Notch"))

            assertEquals("Notch is banned", CommandText.render(message, colors = null))
        } finally {
            GlobalTranslator.translator().removeSource(translations)
        }
    }

    @Test
    fun `colours are written for a terminal and nowhere else`() {
        val message = Component.text("refused", NamedTextColor.RED)

        assertContains(CommandText.render(message, colors), "\u001B[")
        assertEquals("refused", CommandText.render(message, colors = null))
    }

    @Test
    fun `plain text leaves out the colours that a text already holds`() {
        val message = Component.text("\u001B[33mspark\u001B[0m is running")

        assertEquals("spark is running", CommandText.render(message, colors = null))
    }
}
