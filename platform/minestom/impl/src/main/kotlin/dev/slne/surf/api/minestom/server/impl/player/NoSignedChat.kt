package dev.slne.surf.api.minestom.server.impl.player

import dev.slne.surf.api.minestom.chat.ChatSessionHolder
import dev.slne.surf.api.minestom.chat.SignedChat
import net.kyori.adventure.chat.SignedMessage
import net.minestom.server.entity.Player
import org.springframework.context.annotation.Fallback
import org.springframework.stereotype.Service
import java.util.*

/**
 * The [SignedChat] of a server without the signed chat feature: no player has a holder.
 *
 * The feature module declares the bean that replaces it.
 */
@Fallback
@Service
internal class NoSignedChat : SignedChat {

    override fun holder(player: Player): ChatSessionHolder? = null

    override fun holder(uuid: UUID): ChatSessionHolder? = null

    override fun deleteMessage(player: Player, signature: SignedMessage.Signature) {}
}
