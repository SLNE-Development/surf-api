package dev.slne.surf.api.command.impl

import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.renderer.TranslatableComponentRenderer
import net.kyori.adventure.translation.TranslationStore
import java.text.MessageFormat
import java.util.*

/**
 * The English texts of the translation keys that the command DSL sends, for a reader without a
 * Minecraft client, such as a console.
 *
 * The texts are not added to Adventure's `GlobalTranslator`. A proxy renders each message to a
 * player with it, so a player who reads another language would get the English text.
 */
@InternalSurfApi
object CommandTranslations {
    private val renderer = TranslatableComponentRenderer.usingTranslationSource(englishTexts())

    /**
     * Returns [message] with the translations of the command DSL in English. Every other
     * translation stays as it is.
     */
    fun render(message: Component): Component {
        return renderer.render(message, Locale.US)
    }

    private fun englishTexts(): TranslationStore<MessageFormat> {
        val texts = TranslationStore.messageFormat(Key.key("surf", "commands"))

        for (failure in CommandFailureKey.entries) {
            texts.register(failure.key, Locale.US, english(textOf(failure)))
        }
        texts.register(
            "permissions.requires.player",
            Locale.US,
            english("A player is required to run this command here"),
        )
        texts.register(
            "permissions.requires.entity",
            Locale.US,
            english("An entity is required to run this command here"),
        )

        return texts
    }

    private fun english(pattern: String): MessageFormat {
        return MessageFormat(pattern, Locale.US)
    }

    /**
     * Returns the text of [failure] as a `MessageFormat` pattern.
     */
    private fun textOf(failure: CommandFailureKey): String {
        return when (failure) {
            CommandFailureKey.INVALID_VALUE -> "Invalid value \"{0}\""
            CommandFailureKey.INVALID_INTEGER -> "Invalid integer ''{0}''"
            CommandFailureKey.INVALID_DOUBLE -> "Invalid number ''{0}''"
            CommandFailureKey.EMPTY_RANGE -> "Expected a value or a range of values"
            CommandFailureKey.SWAPPED_RANGE -> "The minimum cannot be greater than the maximum"
            CommandFailureKey.INVALID_UUID -> "Invalid UUID"
            CommandFailureKey.INVALID_MINI_MESSAGE -> "Invalid text component: {0}"
            CommandFailureKey.UNKNOWN_PLAYER -> "That player does not exist"
            CommandFailureKey.UNRESOLVED_PLAYER -> "No player has the name {0}"
            CommandFailureKey.UNRESOLVED_PLAYER_UUID -> "No player has the UUID {0}"
            CommandFailureKey.FAILED -> "An unexpected error occurred while running that command"
        }
    }
}
