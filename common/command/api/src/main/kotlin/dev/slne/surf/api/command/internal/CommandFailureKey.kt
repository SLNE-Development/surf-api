package dev.slne.surf.api.command.internal

import dev.slne.surf.api.command.CommandFailureContext
import dev.slne.surf.api.command.fail
import dev.slne.surf.api.messages.Colors
import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component

/**
 * The translation key of every failure that a command argument of surf-api words itself.
 *
 * Each key is one of Minecraft, so a Minecraft client shows it in its own language. A platform
 * without Minecraft's language files registers a text for every entry.
 *
 * [INVALID_VALUE], [INVALID_INTEGER], [INVALID_DOUBLE], [INVALID_MINI_MESSAGE],
 * [UNRESOLVED_PLAYER] and [UNRESOLVED_PLAYER_UUID] have one placeholder, which takes the typed
 * text. The others have none.
 */
@InternalSurfApi
enum class CommandFailureKey(val key: String) {
    INVALID_VALUE("argument.enum.invalid"),
    INVALID_INTEGER("parsing.int.invalid"),
    INVALID_DOUBLE("parsing.double.invalid"),
    EMPTY_RANGE("argument.range.empty"),
    SWAPPED_RANGE("argument.range.swapped"),
    INVALID_UUID("argument.uuid.invalid"),
    INVALID_MINI_MESSAGE("argument.component.invalid"),
    UNKNOWN_PLAYER("argument.player.unknown"),
    UNRESOLVED_PLAYER("commands.fetchprofile.name.failure"),
    UNRESOLVED_PLAYER_UUID("commands.fetchprofile.id.failure"),
}

/**
 * Fails with the error prefix, the translation of [failure] and what [details] appends to it.
 *
 * @param argument fills the placeholder of the translation, or `null` for a key without one
 */
@InternalSurfApi
context(_: CommandFailureContext)
fun failTranslated(
    failure: CommandFailureKey,
    argument: String? = null,
    details: SurfComponentBuilder.() -> Unit = {},
): Nothing {
    val arguments = listOfNotNull(argument)
        .map { text -> Component.text(text, Colors.VARIABLE_VALUE) }

    fail {
        append(Component.translatable(failure.key, Colors.ERROR, arguments))
        details()
    }
}
