package dev.slne.surf.api.paper.command.args

import dev.jorel.commandapi.CommandAPICommand
import dev.jorel.commandapi.CommandTree
import dev.jorel.commandapi.arguments.Argument
import dev.jorel.commandapi.arguments.CustomArgument
import dev.jorel.commandapi.arguments.GreedyStringArgument
import dev.jorel.commandapi.arguments.TextArgument
import dev.slne.surf.api.command.builder.CommandExceptionBuilder
import dev.slne.surf.api.messages.minimessage.miniMessage
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.minimessage.MiniMessage
import net.kyori.adventure.text.minimessage.ParsingException

/**
 * Parses a MiniMessage string into a [Component].
 *
 * Malformed MiniMessage fails the command with the parser's detail message and error position.
 *
 * @param greedy whether the argument consumes the rest of the command line instead of one quoted or
 * unquoted text token
 * @param parser the MiniMessage instance that parses the input; the default resolves every tag, so
 * pass [dev.slne.surf.api.messages.minimessage.stylingOnlyMiniMessage] for input from players
 */
open class MiniMessageArgument(
    nodeName: String,
    greedy: Boolean = false,
    parser: MiniMessage = miniMessage,
) : CustomArgument<Component, String>(
    if (greedy) GreedyStringArgument(nodeName) else TextArgument(nodeName),
    { info ->
        val raw = info.currentInput

        try {
            parser.deserialize(raw)
        } catch (e: ParsingException) {
            throw CustomArgumentException.fromAdventureComponent(
                CommandExceptionBuilder(
                    e.detailMessage(),
                    e.originalText(),
                    e.endIndex(),
                ).build(),
            )
        }
    },
)

inline fun CommandAPICommand.miniMessageArgument(
    nodeName: String,
    optional: Boolean = false,
    greedy: Boolean = false,
    parser: MiniMessage = miniMessage,
    block: Argument<*>.() -> Unit = {},
): CommandAPICommand {
    return withArguments(
        MiniMessageArgument(nodeName, greedy, parser).setOptional(optional).apply(block),
    )
}

inline fun CommandTree.miniMessageArgument(
    nodeName: String,
    optional: Boolean = false,
    greedy: Boolean = false,
    parser: MiniMessage = miniMessage,
    block: Argument<*>.() -> Unit = {},
): CommandTree {
    return then(MiniMessageArgument(nodeName, greedy, parser).setOptional(optional).apply(block))
}
