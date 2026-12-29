package dev.slne.surf.api.command.internal

import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.CommandFailureContext
import dev.slne.surf.api.command.commandFailure
import dev.slne.surf.api.messages.Colors
import dev.slne.surf.api.messages.adventure.buildText
import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component

/**
 * The translation key of every failure that surf-api words itself, in an argument or while a
 * command runs.
 *
 * Each key is one of Minecraft, so a Minecraft client shows it in its own language. For a reader
 * without such a client, such as the console of a proxy, surf-api renders it in English.
 *
 * The translations of [INVALID_VALUE], [INVALID_INTEGER], [INVALID_DOUBLE],
 * [INVALID_MINI_MESSAGE], [UNRESOLVED_PLAYER] and [UNRESOLVED_PLAYER_UUID] have one placeholder,
 * which takes the typed text. The others have none.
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

    /**
     * The command threw something other than a command failure.
     */
    FAILED("command.failed"),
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
    throw translatedFailure(failure, argument, details)
}

/**
 * Returns the exception that [failTranslated] throws, without throwing it.
 *
 * @param argument fills the placeholder of the translation, or `null` for a key without one
 */
@InternalSurfApi
fun translatedFailure(
    failure: CommandFailureKey,
    argument: String? = null,
    details: SurfComponentBuilder.() -> Unit = {},
): CommandSyntaxException {
    val arguments = listOfNotNull(argument)
        .map { text -> Component.text(text, Colors.VARIABLE_VALUE) }
    val message = buildText {
        appendErrorPrefix()
        append(Component.translatable(failure.key, Colors.ERROR).arguments(arguments))
        details()
    }

    return commandFailure(message)
}
