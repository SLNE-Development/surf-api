package dev.slne.surf.api.paper.server.nms.v26_3.chat

import net.minecraft.network.chat.LastSeenMessagesValidator
import net.minecraft.network.chat.MessageSignatureCache

/**
 * Runs [block] holding both chat monitors of one player connection: [messageSignatureCache]
 * outside, [lastSeenMessages] inside.
 *
 * The order is the one `ServerGamePacketListenerImpl.sendPlayerChatMessage` uses while it delivers
 * a signed message; the reverse order can deadlock against that delivery. [block] must not wait
 * for work on another thread and must not take the chat monitors of a second connection.
 */
internal inline fun <T> withChatStateLocks(
    messageSignatureCache: MessageSignatureCache,
    lastSeenMessages: LastSeenMessagesValidator,
    block: () -> T,
): T {
    return synchronized(messageSignatureCache) {
        synchronized(lastSeenMessages) { block() }
    }
}
