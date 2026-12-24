package dev.slne.surf.api.command

import com.mojang.brigadier.exceptions.CommandSyntaxException
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType
import dev.slne.surf.api.command.internal.ComponentMessage
import dev.slne.surf.api.messages.adventure.buildText
import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import net.kyori.adventure.text.Component

/**
 * Fails the running command with [message].
 *
 * The sender sees [message] with its formatting; in a suggestion provider the failure means that
 * there is nothing to suggest.
 *
 * @throws CommandSyntaxException always
 */
@Throws(CommandSyntaxException::class)
context(_: CommandFailureContext)
fun fail(message: Component): Nothing {
    throw commandFailure(message)
}

/**
 * Fails the running command with the error prefix and the text that [message] builds.
 *
 * ```kotlin
 * fail {
 *     error("There is no warp named ")
 *     variableValue(name)
 * }
 * ```
 *
 * @throws CommandSyntaxException always
 */
@Throws(CommandSyntaxException::class)
context(_: CommandFailureContext)
fun fail(message: SurfComponentBuilder.() -> Unit): Nothing {
    val component = buildText {
        appendErrorPrefix()
        message()
    }

    fail(component)
}

/**
 * Returns the exception that [fail] throws for [message], without throwing it.
 *
 * It needs no [CommandFailureContext], because it has no effect until something throws it. Use it
 * in a Brigadier `ArgumentType` or a raw node, which have no context, and in code that hands the
 * failure on. A plain Brigadier node does not convert the message for the platform, so its sender
 * may see the text without formatting.
 *
 * The [raw message][CommandSyntaxException.getRawMessage] of the exception is a `ComponentLike` of
 * [message].
 */
fun commandFailure(message: Component): CommandSyntaxException {
    return SimpleCommandExceptionType(ComponentMessage(message)).create()
}
