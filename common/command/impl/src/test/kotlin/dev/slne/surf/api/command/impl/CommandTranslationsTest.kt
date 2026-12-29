package dev.slne.surf.api.command.impl

import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.messages.adventure.plain
import net.kyori.adventure.text.Component
import net.kyori.adventure.translation.GlobalTranslator
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CommandTranslationsTest {

    @Test
    fun `every built-in failure reads as english, with the typed text if its key takes one`() {
        for (failure in CommandFailureKey.entries) {
            val message = Component.translatable(failure.key, Component.text("typed"))

            val text = CommandTranslations.render(message).plain()

            assertFalse(failure.key in text, text)
            assertEquals(failure in FAILURES_OF_A_TYPED_TEXT, "typed" in text, text)
        }
    }

    @Test
    fun `the failures of a command without a player or an entity read as english`() {
        val player = Component.translatable("permissions.requires.player")
        val entity = Component.translatable("permissions.requires.entity")

        assertEquals(
            "A player is required to run this command here",
            CommandTranslations.render(player).plain(),
        )
        assertEquals(
            "An entity is required to run this command here",
            CommandTranslations.render(entity).plain(),
        )
    }

    @Test
    fun `a translation with a key of another owner stays as it is`() {
        val message = Component.translatable("shop.closed", Component.text("typed"))

        assertEquals(message, CommandTranslations.render(message))
    }

    @Test
    fun `the global translator does not know the texts`() {
        CommandTranslations.render(Component.translatable(CommandFailureKey.FAILED.key))

        val isKnown = GlobalTranslator.translator()
            .canTranslate(CommandFailureKey.FAILED.key, Locale.US)

        assertFalse(isKnown)
    }

    private companion object {
        val FAILURES_OF_A_TYPED_TEXT = setOf(
            CommandFailureKey.INVALID_VALUE,
            CommandFailureKey.INVALID_INTEGER,
            CommandFailureKey.INVALID_DOUBLE,
            CommandFailureKey.INVALID_MINI_MESSAGE,
            CommandFailureKey.UNRESOLVED_PLAYER,
            CommandFailureKey.UNRESOLVED_PLAYER_UUID,
        )
    }
}
