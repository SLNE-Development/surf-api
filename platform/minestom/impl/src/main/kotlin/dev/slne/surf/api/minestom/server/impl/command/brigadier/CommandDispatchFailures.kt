package dev.slne.surf.api.minestom.server.impl.command.brigadier

import com.mojang.brigadier.Message
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.command.impl.CommandTranslations
import dev.slne.surf.api.minestom.command.exception.componentOrNull
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.Component.text
import net.kyori.adventure.text.Component.translatable
import net.kyori.adventure.text.ComponentLike
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.translation.GlobalTranslator
import net.minestom.server.adventure.MinestomAdventure
import net.minestom.server.command.CommandSender
import net.minestom.server.entity.Player

private const val CONTEXT_LENGTH = 10
private const val HERE_KEY = "command.context.here"
private const val UNKNOWN_COMMAND_KEY = "command.unknown.command"
private const val UNKNOWN_ARGUMENT_KEY = "command.unknown.argument"

/**
 * Reports [failure] to [sender] in vanilla's layout: a heading with the failure message, then the
 * input with the failing remainder underlined and followed by a marker.
 *
 * The heading reads "unknown command" for a failure at the start of [input] and "unknown argument"
 * for one later on.
 */
internal fun reportSyntaxFailure(
    sender: CommandSender,
    input: String,
    failure: CommandSyntaxException,
) {
    val raw = failure.rawMessage
    val message = raw?.formattedComponentOrNull()
        ?: raw?.string?.takeIf(String::isNotBlank)?.let { text ->
            text(text, NamedTextColor.RED)
        }

    report(sender, input, failure.cursor, message)
}

/**
 * Returns the component that this message holds, of the CommandAPI or of the command DSL, or `null`
 * if it holds only text.
 */
internal fun Message.formattedComponentOrNull(): Component? {
    return componentOrNull() ?: (this as? ComponentLike)?.asComponent()
}

/**
 * Reports an input that no command registry resolved, marking the whole input as the failing part.
 */
internal fun reportUnknownCommand(sender: CommandSender, input: String) {
    report(sender, input, cursor = 0, message = null)
}

private fun report(
    sender: CommandSender,
    input: String,
    cursor: Int,
    message: Component?,
) {
    val heading = if (cursor > 0) UNKNOWN_ARGUMENT_KEY else UNKNOWN_COMMAND_KEY

    val body = text().append(translatable(heading, NamedTextColor.RED))

    if (message != null) {
        body.append(text(": ", NamedTextColor.RED)).append(message)
    }

    body.appendNewline().append(contextOf(input, cursor))

    sender.sendTranslated(body.build())
}

/**
 * The context line: up to [CONTEXT_LENGTH] characters before [cursor], the remainder underlined and
 * a trailing marker. Clicking it suggests [input] as a command.
 */
private fun contextOf(input: String, cursor: Int): Component {
    val clamped = cursor.coerceIn(0, input.length)
    val context = text()
        .color(NamedTextColor.GRAY)
        .clickEvent(ClickEvent.suggestCommand("/$input"))

    if (clamped > CONTEXT_LENGTH) {
        context.append(text("..."))
    }

    context.append(
        text(input.substring((clamped - CONTEXT_LENGTH).coerceAtLeast(0), clamped)),
    )

    if (clamped < input.length) {
        context.append(
            text(input.substring(clamped))
                .color(NamedTextColor.RED)
                .decorate(TextDecoration.UNDERLINED),
        )
    }

    context.append(
        translatable(HERE_KEY)
            .color(NamedTextColor.RED)
            .decorate(TextDecoration.ITALIC),
    )

    return context.build()
}

/**
 * Sends [message] with its translation keys resolved on the server, except to a player, whose
 * client resolves them in its own language. The keys of the command DSL are resolved in English.
 */
internal fun CommandSender.sendTranslated(message: Component) {
    if (this is Player) {
        sendMessage(message)
    } else {
        val english = CommandTranslations.render(message)

        sendMessage(GlobalTranslator.render(english, MinestomAdventure.getDefaultLocale()))
    }
}
