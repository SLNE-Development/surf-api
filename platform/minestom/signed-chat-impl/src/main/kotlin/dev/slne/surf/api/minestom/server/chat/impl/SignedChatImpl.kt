package dev.slne.surf.api.minestom.server.chat.impl

import dev.slne.surf.api.minestom.chat.ChatSessionHolder
import dev.slne.surf.api.minestom.chat.SignedChat
import dev.slne.surf.api.minestom.server.SurfMinestomServer
import dev.slne.surf.api.minestom.server.chat.SignedChatFeature
import net.kyori.adventure.chat.SignedMessage
import net.minestom.server.entity.Player
import org.springframework.stereotype.Service
import java.util.*

/**
 * The [SignedChat] of a server that has the signed chat module.
 *
 * Holders exist while [SignedChatFeature] is loaded, so a server that did not install the feature
 * has none, and deleting a message does nothing.
 */
@Service
internal class SignedChatImpl(private val server: SurfMinestomServer) : SignedChat {

    override fun holder(player: Player): ChatSessionHolder? {
        return ChatSessionHolderImpl.fromPlayer(player)
    }

    override fun holder(uuid: UUID): ChatSessionHolder? = ChatSessionHolderImpl.fromUuid(uuid)

    override fun deleteMessage(player: Player, signature: SignedMessage.Signature) {
        if (server.feature(SignedChatFeature.ID) == null) return

        ChatSessionHolderImpl.deleteMessage(player, signature)
    }
}
