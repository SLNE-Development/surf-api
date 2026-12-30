package dev.slne.surf.microservice.runtime.command

import dev.slne.surf.api.command.impl.CommandTranslations
import io.papermc.pearl.console.log4j.PearlStripAnsiConverter
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.ansi.ANSIComponentSerializer
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import net.kyori.adventure.translation.GlobalTranslator
import java.util.*

/**
 * Turns the messages of commands into the text that the console and `microservicectl` print.
 */
internal object CommandText {
    /**
     * Returns [message] in English, with the ANSI colours of [colors] or as plain text if it is
     * `null`. The command DSL's translations are resolved first, then those of Adventure's
     * `GlobalTranslator`.
     */
    fun render(message: Component, colors: ANSIComponentSerializer?): String {
        val translated = GlobalTranslator.render(CommandTranslations.render(message), Locale.US)
        if (colors != null) return colors.serialize(translated)

        val text = PlainTextComponentSerializer.plainText().serialize(translated)

        return PearlStripAnsiConverter.strip(text)
    }
}
