package dev.slne.surf.api.command

import com.mojang.brigadier.context.CommandContext
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.text.Component
import org.jetbrains.annotations.ApiStatus

/**
 * Marks the receivers of the command DSL, so that a nested block cannot call the members of an
 * outer one implicitly.
 */
@DslMarker
@Target(AnnotationTarget.CLASS)
annotation class CommandDsl

/**
 * A context in which a command can [fail]: an execution, the resolution of an argument or a request
 * for suggestions.
 *
 * A function that fails declares this context itself:
 *
 * ```kotlin
 * context(_: CommandFailureContext)
 * fun requireOpen(shop: Shop) {
 *     if (!shop.isOpen) fail { error("The shop is closed.") }
 * }
 * ```
 *
 * An extension of [SurfCommandContext], [ArgumentContext] or [SuggestionContext] must not declare
 * it: its receiver is the context already, and a second one makes [fail] ambiguous.
 *
 * The compiler checks where a call is written, not when it runs. A lambda that a command hands to a
 * scheduler or a callback still compiles, and its failure does not reach the sender.
 */
@CommandDsl
sealed interface CommandFailureContext

/**
 * One execution of a command.
 *
 * The arguments are resolved before the executor starts, so reading them never suspends.
 *
 * @param S the sender type of the platform
 */
@CommandDsl
@ApiStatus.NonExtendable
interface SurfCommandContext<out S : Audience> : CommandFailureContext {
    /**
     * Who issued the command. Its permissions count, and `/execute` does not change it.
     */
    val sender: S

    /**
     * The whole command line as Brigadier parsed it.
     */
    val input: String

    /**
     * Brigadier's context of this execution. The type of its source depends on the platform.
     */
    val brigadier: CommandContext<*>

    /**
     * Returns whether the [sender] has [permission].
     */
    fun hasPermission(permission: String): Boolean

    /**
     * Answers the command with [message], as Minecraft's own commands do.
     *
     * On Paper and Minestom the reply goes to the executor, the entity that `/execute as` sets,
     * if that is a player, and to the [sender] otherwise; on Velocity and in a service it goes to
     * the [sender]. On Paper a silent source, such as a function, gets nothing. No gamerule hides
     * the reply, and nobody else gets a copy. A message that has to reach the sender in any case
     * goes to `sender.sendMessage`.
     */
    fun sendReply(message: Component)

    /**
     * Answers the command like [sendReply] with one message, and gives the [sender] a second text
     * if the reply goes to another player, as with `/execute as`.
     *
     * A silent source sends neither.
     *
     * @param toSender builds the text for the sender; it runs only if that text is sent
     */
    fun sendReply(message: Component, toSender: () -> Component)

    /**
     * Returns the value of this argument in this execution.
     *
     * @throws IllegalStateException if the argument is not on the path of this command line or is
     *   not resolved yet
     */
    operator fun <T> CommandArgument<T>.invoke(): T
}

/**
 * The context of an argument that is being resolved. The earlier arguments of its path are
 * readable.
 */
@ApiStatus.NonExtendable
interface ArgumentContext<out S : Audience> : SurfCommandContext<S> {
    /**
     * Name of the argument that is being resolved.
     */
    val name: String

    /**
     * The part of [input] that belongs to the argument that is being resolved.
     */
    val argumentInput: String
}

/**
 * One request for suggestions for an argument.
 *
 * An earlier argument is resolved when it is first read, together with the arguments before it on
 * the path. A [fail] in the provider or in one of these arguments means that there is nothing to
 * suggest.
 *
 * A provider runs in the scope of the command's owner, not necessarily on the thread that asked. It
 * is cancelled when a command of this DSL is asked for suggestions for another input of the sender,
 * or when the sender leaves, so it has to stay cancellable.
 *
 * @param S the sender type of the platform
 */
@CommandDsl
@ApiStatus.NonExtendable
interface SuggestionContext<out S : Audience> : CommandFailureContext {
    /**
     * Who asks for suggestions.
     */
    val sender: S

    /**
     * The text typed for the argument so far.
     */
    val input: String

    /**
     * Returns the value of an earlier argument of the path. The first read resolves it and the
     * arguments before it, and the read fails if one of them does.
     *
     * @throws IllegalStateException if the argument does not precede the one being suggested or
     *   needs the executor
     */
    suspend operator fun <T> CommandArgument<T>.invoke(): T

    /**
     * Suggests [text] as a replacement for [input] from [offset] on.
     *
     * A [text] that does not start with that part of [input], ignoring case, is dropped.
     *
     * @param tooltip shown while the player points at the suggestion, or `null` for none
     * @param offset the index in [input] at which [text] starts
     */
    fun suggest(text: String, tooltip: Component? = null, offset: Int = 0)
}
