package dev.slne.surf.api.minestom.chat

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.crypto.ChatSession
import java.util.*

/**
 * The player a [RemoteSignedMessage] came from, as far as the receiving server knows them.
 *
 * [session] is the chat session the message was signed under. It is `null` for a sender that had
 * none, in which case the message is shown as unsigned.
 */
class RemoteChatSender @InternalSurfApi constructor(
    val uuid: UUID,
    val username: String,
    val session: ChatSession?,
) {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteChatSender) return false

        return uuid == other.uuid && username == other.username && session == other.session
    }

    override fun hashCode(): Int {
        var result = uuid.hashCode()
        result = 31 * result + username.hashCode()
        result = 31 * result + session.hashCode()

        return result
    }

    override fun toString(): String = "RemoteChatSender(uuid=$uuid, username=$username)"
}
