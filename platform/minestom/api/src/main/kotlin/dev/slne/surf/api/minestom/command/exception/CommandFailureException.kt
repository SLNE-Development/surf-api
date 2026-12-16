package dev.slne.surf.api.minestom.command.exception

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
import java.io.Serial

/**
 * Fails a command with a message for the sender.
 *
 * An executor reports [component] to the sender. A custom argument parser that throws it fails the
 * argument at its start. It is unrelated to Brigadier's `CommandSyntaxException`, so a handler for
 * that type does not catch it.
 *
 * @property component the message shown to the sender, or `null` for none
 * @property input the command input the failure refers to
 * @property cursor the position in [input] at which the failure occurred
 */
open class CommandFailureException(
    val component: Component?,
    val input: String? = null,
    val cursor: Int? = null,
    cause: Throwable? = null,
) : RuntimeException(
    component?.let { PlainTextComponentSerializer.plainText().serialize(it) },
    cause,
) {
    companion object {
        @Serial
        private const val serialVersionUID: Long = 3418276095513247802L
    }
}
