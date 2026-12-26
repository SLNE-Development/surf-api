package dev.slne.surf.api.command.argument

import com.mojang.brigadier.arguments.StringArgumentType
import dev.slne.surf.api.command.CommandArgumentType
import dev.slne.surf.api.command.internal.CommandFailureKey
import dev.slne.surf.api.command.internal.failTranslated
import dev.slne.surf.api.command.map
import dev.slne.surf.api.command.nativeArgument
import dev.slne.surf.api.messages.minimessage.miniMessage
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.ParsingException

/**
 * The key of every Brigadier string type: the command line cannot tell them apart.
 */
internal const val STRING_KEY = "brigadier:string"

/**
 * One word of letters, digits, `_`, `-`, `.` and `+`.
 */
fun word(): CommandArgumentType<Audience, String> {
    return nativeArgument(STRING_KEY) { StringArgumentType.word() }
        .writtenAs { text -> text }
}

/**
 * A word, or any text in quotes.
 */
fun string(): CommandArgumentType<Audience, String> {
    return nativeArgument(STRING_KEY) { StringArgumentType.string() }
        .writtenAs(StringArgumentType::escapeIfRequired)
}

/**
 * The rest of the line, as it was typed.
 */
fun greedyString(): CommandArgumentType<Audience, String> {
    return nativeArgument(
        STRING_KEY,
        isGreedy = true,
        type = { StringArgumentType.greedyString() },
    ).writtenAs { text -> text }
}

/**
 * A MiniMessage text, converted into its [Component].
 *
 * @param greedy whether the argument reads the rest of the line instead of one word or quoted text
 * @param parser reads the text; the default resolves every tag, so pass
 *   [dev.slne.surf.api.messages.minimessage.stylingOnlyMiniMessage] for input from players
 */
fun miniMessage(
    greedy: Boolean = false,
    parser: MiniMessage = miniMessage,
): CommandArgumentType<Audience, Component> {
    val text = if (greedy) greedyString() else string()
    val writeText = checkNotNull(text.format)

    return text.map(
        format = { component -> writeText(parser.serialize(component)) },
        mapper = { input ->
            try {
                parser.deserialize(input)
            } catch (e: ParsingException) {
                failTranslated(CommandFailureKey.INVALID_MINI_MESSAGE, argumentInput) {
                    appendNewline()
                    appendErrorPrefix()
                    spacer(e.detailMessage().orEmpty())
                }
            }
        },
    )
}
