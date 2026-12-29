package dev.slne.surf.api.command.impl

import com.mojang.brigadier.Command
import com.mojang.brigadier.Message
import com.mojang.brigadier.exceptions.CommandSyntaxException
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component

/**
 * What the shared command implementation asks of a platform. Any thread may call it.
 *
 * @param Source the source type of the platform's Brigadier nodes
 * @param S the sender type of the platform
 */
@InternalSurfApi
interface CommandPlatform<Source, S : Audience> {
    /**
     * Returns whose permissions and requirements count for [source].
     */
    fun senderOf(source: Source): S

    fun hasPermission(sender: S, permission: String): Boolean

    /**
     * Returns what identifies the sender of [source] from one suggestion request to the next, such
     * as the UUID of a player, or else the sender object. It is never the source, which a platform
     * may create anew for every request.
     */
    fun requestKey(source: Source): Any

    /**
     * Returns whether the calling thread owns [source], so that a command can start on it.
     */
    fun isOwned(source: Source): Boolean

    /**
     * Returns the dispatcher of the thread that owns [source], or `null` for the dispatcher of
     * [scope]. A command of [scope] starts on it if the calling thread does not own [source], and
     * resumes on it after a suspension.
     */
    fun dispatcherOf(source: Source, scope: CoroutineScope): CoroutineDispatcher?

    /**
     * Returns [message], a failure or a reply, as the sender of [source] has to receive it. A
     * platform renders it for a sender whose client cannot translate it.
     */
    fun messageFor(source: Source, message: Component): Component {
        return message
    }

    /**
     * Returns the message of the platform that shows [component] with its formatting.
     */
    fun toMessage(component: Component): Message

    /**
     * Shows [failure] to the sender of [source], in the layout the platform uses for a failure
     * without a position. Its message comes from [toMessage] if the failure was one of a
     * component.
     */
    fun report(source: Source, failure: CommandSyntaxException)

    /**
     * Answers the command of [source] with [message].
     *
     * The default sends it to the sender, as [messageFor] returns it, and never runs [toSender],
     * which fits a platform on which nobody runs a command for someone else.
     *
     * @param toSender builds the text for the sender of a reply that goes to another player, or is
     *   `null` without one
     */
    fun reply(source: Source, message: Component, toSender: (() -> Component)?) {
        senderOf(source).sendMessage(messageFor(source, message))
    }

    /**
     * Returns the command that a compiled node holds to run [command], for a platform that reads
     * from the command of a node where to run a line.
     */
    fun nodeCommand(command: Command<Source>): Command<Source> {
        return command
    }
}
