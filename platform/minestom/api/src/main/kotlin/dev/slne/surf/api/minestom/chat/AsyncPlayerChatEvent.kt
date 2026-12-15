package dev.slne.surf.api.minestom.chat

import dev.slne.surf.api.event.SurfAsyncEvent
import dev.slne.surf.api.event.SurfCancellableEvent
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.audience.Audience
import net.kyori.adventure.chat.SignedMessage
import net.kyori.adventure.text.Component
import net.minestom.server.entity.Player

/**
 * Fired through the surf event bus when a [Player] sends a chat message.
 *
 * Listeners are `@SurfEventHandler` methods of beans. They run off the tick thread and may suspend
 * or block without affecting the tick rate. Messages from one player are processed in order, so a
 * slow listener delays that player's next message.
 *
 * ```
 * @Component
 * class ChatFormat(private val prefixes: PrefixDatabase) {
 *     @SurfEventHandler
 *     suspend fun onChat(event: AsyncPlayerChatEvent) {
 *         val prefix = prefixes.load(event.player.uuid) // suspending or blocking, both fine
 *         event.renderer = ChatRenderer.viewerUnaware { _, name, message ->
 *             Component.text()
 *                 .append(prefix)
 *                 .append(name)
 *                 .append(Component.text(": "))
 *                 .append(message)
 *                 .build()
 *         }
 *     }
 * }
 * ```
 */
class AsyncPlayerChatEvent @InternalSurfApi constructor(
    val player: Player,

    /**
     * The [Audience]s the message is sent to. Add or remove entries to change the recipients.
     */
    val viewers: MutableSet<Audience>,

    /**
     * Renders [message] into the component shown to each viewer.
     */
    var renderer: ChatRenderer,

    /**
     * The user-supplied message.
     */
    var message: Component,

    /**
     * The original and unmodified user-supplied message.
     *
     * The value will **not** reflect changes made through [message].
     */
    val originalMessage: Component,

    /**
     * The signed message backing this event.
     *
     * Changes made in this event will **not** update the signed message.
     */
    val signedMessage: SignedMessage,
) : SurfAsyncEvent(), SurfCancellableEvent {

    /**
     * Whether the message is dropped instead of being sent to [viewers].
     */
    override var isCancelled = false
}
