package dev.slne.surf.api.velocity.command.args

import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.context.CommandContext
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType
import com.velocitypowered.api.command.VelocityBrigadierMessage
import dev.jorel.commandapi.CommandAPICommand
import dev.jorel.commandapi.CommandTree
import dev.jorel.commandapi.arguments.Argument
import dev.jorel.commandapi.arguments.CommandAPIArgumentType
import dev.jorel.commandapi.executors.CommandArguments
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
 * CommandAPI does not treat a greedy [MiniMessageArgument] as greedy, so it does not check that the
 * argument is last; place it last.
 *
 * @param greedy whether the argument consumes the rest of the command line instead of one quoted or
 * unquoted text token
 * @param parser the MiniMessage instance that parses the input; the default resolves every tag, so
 * pass [dev.slne.surf.api.messages.minimessage.stylingOnlyMiniMessage] for input from players
 */
open class MiniMessageArgument(
    nodeName: String,
    private val greedy: Boolean = false,
    private val parser: MiniMessage = miniMessage,
) : Argument<Component>(
    nodeName,
    { if (greedy) StringArgumentType.greedyString() else StringArgumentType.string() },
) {
    override fun getPrimitiveType(): Class<Component> {
        return Component::class.java
    }

    override fun getArgumentType(): CommandAPIArgumentType? {
        return if (greedy) {
            CommandAPIArgumentType.PRIMITIVE_GREEDY_STRING
        } else {
            CommandAPIArgumentType.PRIMITIVE_TEXT
        }
    }

    override fun <Source> parseArgument(
        cmdCtx: CommandContext<Source>,
        key: String,
        previousArgs: CommandArguments,
    ): Component {
        val raw = StringArgumentType.getString(cmdCtx, key)

        try {
            return parser.deserialize(raw)
        } catch (e: ParsingException) {
            throw SimpleCommandExceptionType(
                VelocityBrigadierMessage.tooltip(
                    CommandExceptionBuilder(
                        e.detailMessage(),
                        e.originalText(),
                        e.endIndex(),
                    ).build(),
                ),
            ).create()
        }
    }
}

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
