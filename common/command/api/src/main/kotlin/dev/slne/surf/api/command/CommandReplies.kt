package dev.slne.surf.api.command

import dev.slne.surf.api.messages.adventure.buildText
import dev.slne.surf.api.messages.builder.SurfComponentBuilder
import net.kyori.adventure.text.Component

/**
 * Answers the command with the text that [message] builds, without a prefix.
 *
 * ```kotlin
 * executes {
 *     sendReply { success("Warp created.") }
 * }
 * ```
 *
 * @see SurfCommandContext.sendReply
 */
fun SurfCommandContext<*>.sendReply(message: SurfComponentBuilder.() -> Unit) {
    sendReply(buildText(message))
}

/**
 * Answers the command with the text that [message] builds, and gives the sender the text of
 * [toSender] if the reply goes to another player, as with `/execute as`. Neither gets a prefix.
 *
 * ```kotlin
 * executes {
 *     val player = playerOrThrow()
 *     warps.create(player, name())
 *
 *     sendReply(
 *         toSender = { success("${player.name}'s warp was created.") },
 *     ) {
 *         success("Your warp was created.")
 *     }
 * }
 * ```
 *
 * [toSender] runs only if its text is sent.
 *
 * @see SurfCommandContext.sendReply
 */
fun SurfCommandContext<*>.sendReply(
    toSender: SurfComponentBuilder.() -> Unit,
    message: SurfComponentBuilder.() -> Unit,
) {
    sendReply(buildText(message)) { buildText(toSender) }
}

/**
 * Answers the command with [message], and gives the sender [toSender] if the reply goes to another
 * player.
 *
 * @see SurfCommandContext.sendReply
 */
fun SurfCommandContext<*>.sendReply(message: Component, toSender: Component) {
    sendReply(message) { toSender }
}
