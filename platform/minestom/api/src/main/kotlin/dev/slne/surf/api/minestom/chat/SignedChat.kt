package dev.slne.surf.api.minestom.chat

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import net.kyori.adventure.chat.SignedMessage
import net.minestom.server.entity.Player
import org.jetbrains.annotations.ApiStatus
import java.util.*

/**
 * Looks up the secure chat state of the players.
 *
 * A server that does not run signed chat has no holders: the lookups return `null` and
 * [deleteMessage] does nothing. The extensions on [Player], such as [Player.chatSessionHolder],
 * go through this bean and need no injection.
 *
 * Only surf-api implements this interface.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface SignedChat {

    /**
     * The secure chat state of [player], or `null` when the server does not run signed chat or the
     * player is no longer online.
     */
    fun holder(player: Player): ChatSessionHolder?

    /**
     * The secure chat state of the online player [uuid], or `null` when the server does not run
     * signed chat or no such player is online.
     */
    fun holder(uuid: UUID): ChatSessionHolder?

    /**
     * Deletes the message with [signature] from [player]'s chat; [player] needs no holder.
     *
     * Does nothing when the server does not run signed chat, since then no message carries a
     * signature.
     */
    fun deleteMessage(player: Player, signature: SignedMessage.Signature)

    @InternalSurfApi
    companion object {

        /**
         * The server's signed chat, for the extensions of this package.
         */
        @InternalSurfApi
        val instance by surfBean<SignedChat>()
    }
}
