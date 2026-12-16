package dev.slne.surf.api.minestom.server.chat.impl

import dev.slne.surf.api.minestom.chat.ChatSessionHolder
import dev.slne.surf.api.minestom.chat.RemoteChatSender
import dev.slne.surf.api.minestom.chat.RemoteSignedMessage
import dev.slne.surf.api.minestom.extension.ConnectionManager
import dev.slne.surf.api.minestom.server.chat.SignedChatFeatureBuilder
import dev.slne.surf.api.minestom.server.chat.impl.signature.*
import net.kyori.adventure.chat.SignedMessage
import net.kyori.adventure.text.Component
import net.minestom.server.crypto.ChatSession
import net.minestom.server.crypto.MessageSignature
import net.minestom.server.entity.GameMode
import net.minestom.server.entity.Player
import net.minestom.server.network.packet.server.play.DeleteChatPacket
import net.minestom.server.network.packet.server.play.PlayerInfoRemovePacket
import net.minestom.server.network.packet.server.play.PlayerInfoUpdatePacket
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * The secure chat state of one player while the signed chat feature is installed.
 *
 * Instances are bound to one [Player] object. A reconnecting player with the same UUID gets a new
 * holder; [fromPlayer] never returns the holder of an earlier connection.
 */
internal class ChatSessionHolderImpl(
    override val player: Player,
    val handler: PlayerChatHandler,
) : ChatSessionHolder {

    override val chatSession: ChatSession?
        get() = handler.chatSession?.asData()

    override fun sendSignedMessage(
        message: SignedMessage,
        boundName: Component,
        unsignedContent: Component?,
    ) {
        val signed = (message as? PlayerChatMessage.AdventureView)?.playerChatMessage

        if (signed == null) {
            player.sendMessage(unsignedContent ?: Component.text(message.message()))

            return
        }

        OutgoingChatMessage.create(signed).sendToPlayer(
            handler = handler,
            chatType = BoundChatType(SurfChatTypes.raw, boundName),
            unsigned = unsignedContent,
        )
    }

    override fun captureSignedMessage(
        message: SignedMessage,
        unsignedContent: Component?,
    ): RemoteSignedMessage? {
        val signed = (message as? PlayerChatMessage.AdventureView)?.playerChatMessage ?: return null

        val sender = RemoteChatSender(signed.link.sender, player.username, chatSession)

        return RemoteSignedMessage(
            sender = sender,
            sessionId = signed.link.sessionId,
            index = signed.link.index,
            signature = signed.signature,
            content = signed.signedBody.content,
            timestamp = signed.signedBody.timeStamp,
            salt = signed.signedBody.salt,
            lastSeen = signed.signedBody.lastSeen.entries,
            unsignedContent = unsignedContent,
        )
    }

    override fun sendRemoteSignedMessage(
        message: RemoteSignedMessage,
        boundName: Component,
    ) {
        if (!handler.acceptsChatMessages()) return

        val sender = message.sender
        val signed = PlayerChatMessage(
            link = SignedMessageLink(message.index, sender.uuid, message.sessionId),
            signature = message.signature,
            signedBody = SignedMessageBody(
                message.content,
                message.timestamp,
                message.salt,
                LastSeenMessages(message.lastSeen),
            ),
            unsignedContent = message.unsignedContent,
            filterMask = FILTER_MASK_PASS_THROUGH,
        )

        // A sender unknown to this server gets a temporary tab-list entry, so the client can
        // resolve and verify the message; the entry is removed again after the message.
        val announce = ConnectionManager.getOnlinePlayerByUuid(sender.uuid) == null

        if (announce) {
            player.sendPacket(remoteSenderInfoPacket(sender))
        }

        handler.sendPlayerChatMessage(signed, BoundChatType(SurfChatTypes.raw, boundName))

        if (announce) {
            player.sendPacket(PlayerInfoRemovePacket(sender.uuid))
        }
    }

    override fun deleteMessage(signature: SignedMessage.Signature) {
        deleteMessage(player, signature)
    }

    private fun remoteSenderInfoPacket(sender: RemoteChatSender): PlayerInfoUpdatePacket {
        val actions = EnumSet.of(PlayerInfoUpdatePacket.Action.ADD_PLAYER)

        if (sender.session != null) {
            actions.add(PlayerInfoUpdatePacket.Action.INITIALIZE_CHAT)
        }

        return PlayerInfoUpdatePacket(
            actions,
            PlayerInfoUpdatePacket.Entry(
                sender.uuid,
                sender.username,
                emptyList(),
                false,
                0,
                GameMode.ADVENTURE,
                null,
                sender.session,
                0,
                false,
            ),
        )
    }

    companion object {
        private val holders = ConcurrentHashMap<UUID, ChatSessionHolderImpl>()

        fun fromPlayer(player: Player): ChatSessionHolderImpl? {
            return holders[player.uuid]
                ?.takeIf { it.player === player }
        }

        fun fromUuid(uuid: UUID): ChatSessionHolderImpl? = holders[uuid]

        fun deleteMessage(player: Player, signature: SignedMessage.Signature) {
            val packed = MessageSignature.Packed(MessageSignature(signature.bytes()))
            player.sendPacket(DeleteChatPacket(packed))
        }

        /**
         * Returns the holder of [player], creating it on first use. Returns `null` for a player
         * that is no longer online.
         */
        fun create(player: Player, settings: SignedChatFeatureBuilder): ChatSessionHolderImpl? {
            if (!player.isOnline) return null

            return holders.compute(player.uuid) { _, existing ->
                existing?.takeIf { it.player === player }
                    ?: ChatSessionHolderImpl(player, PlayerChatHandler(player, settings))
            }
        }

        /**
         * Removes and returns the holder of [player]; does not close its handler. Returns `null`
         * when the stored holder belongs to a different [Player] object.
         */
        fun remove(player: Player): ChatSessionHolderImpl? {
            val holder = holders[player.uuid]?.takeIf { it.player === player } ?: return null

            holders.remove(player.uuid, holder)

            return holder
        }

        /**
         * Closes the handlers of all holders and removes them.
         */
        fun clear() {
            for (holder in holders.values) {
                holder.handler.close()
            }

            holders.clear()
        }
    }
}
