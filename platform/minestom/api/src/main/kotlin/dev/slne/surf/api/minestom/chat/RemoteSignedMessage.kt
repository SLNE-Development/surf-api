package dev.slne.surf.api.minestom.chat

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.text.Component
import net.minestom.server.crypto.ChatSession
import net.minestom.server.crypto.MessageSignature
import net.minestom.server.network.NetworkBuffer
import java.time.Instant
import java.util.*

/**
 * A signed chat message and its [sender] in a form that survives leaving this server.
 *
 * It carries everything a client needs to verify the signature, so a server that never saw the
 * sender can still show the message as signed. A message from a sender without a chat session has
 * no [signature], a nil [sessionId] and is shown as unsigned.
 *
 * A message crosses a server boundary as the bytes of [encode], read back with [decode]. The codec
 * behind both maps every field by hand and has to be extended together with this class.
 *
 * @see ChatSessionHolder.captureSignedMessage
 * @see ChatSessionHolder.sendRemoteSignedMessage
 */
class RemoteSignedMessage @InternalSurfApi constructor(
    val sender: RemoteChatSender,
    val sessionId: UUID,

    /**
     * The position of the message in the signature chain of its session.
     */
    val index: Int,

    val signature: MessageSignature?,

    /**
     * The message as it was signed, which is the plain text the sender typed.
     */
    val content: String,
    val timestamp: Instant,
    val salt: Long,

    /**
     * The signatures of the messages the sender had seen, which the signature also covers.
     */
    val lastSeen: List<MessageSignature>,

    /**
     * What the receiver sees instead of [content].
     */
    val unsignedContent: Component?,
) {

    /**
     * Encodes this message into bytes that [decode] reads back into an equal message.
     *
     * The format is opaque and carries a version. Only a surf-api of the same format version can
     * decode it.
     */
    fun encode(): ByteArray = NetworkBuffer.makeArray(RemoteSignedMessageCodec, this)

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RemoteSignedMessage) return false

        return sender == other.sender &&
            sessionId == other.sessionId &&
            index == other.index &&
            signature == other.signature &&
            content == other.content &&
            timestamp == other.timestamp &&
            salt == other.salt &&
            lastSeen == other.lastSeen &&
            unsignedContent == other.unsignedContent
    }

    override fun hashCode(): Int {
        var result = sender.hashCode()
        result = 31 * result + sessionId.hashCode()
        result = 31 * result + index
        result = 31 * result + signature.hashCode()
        result = 31 * result + content.hashCode()
        result = 31 * result + timestamp.hashCode()
        result = 31 * result + salt.hashCode()
        result = 31 * result + lastSeen.hashCode()
        result = 31 * result + unsignedContent.hashCode()

        return result
    }

    override fun toString(): String {
        return "RemoteSignedMessage(sender=$sender, index=$index, content=$content)"
    }

    companion object {

        /**
         * Reads a message from the [bytes] that [encode] produced.
         *
         * @throws IllegalArgumentException when [bytes] have another format version, end before the
         * message does or continue after it
         */
        fun decode(bytes: ByteArray): RemoteSignedMessage {
            val buffer = NetworkBuffer.wrap(bytes, 0, bytes.size)
            val message = try {
                buffer.read(RemoteSignedMessageCodec)
            } catch (e: IndexOutOfBoundsException) {
                throw IllegalArgumentException("RemoteSignedMessage bytes are truncated", e)
            }

            require(buffer.readIndex() == bytes.size.toLong()) {
                "RemoteSignedMessage bytes continue after the message"
            }

            return message
        }
    }
}

private object RemoteSignedMessageCodec : NetworkBuffer.Type<RemoteSignedMessage> {

    private const val FORMAT_VERSION: Byte = 1

    private val session = ChatSession.SERIALIZER.optional()
    private val signature = MessageSignature.SERIALIZER.optional()
    private val lastSeen = MessageSignature.SERIALIZER.list()
    private val unsignedContent = NetworkBuffer.JSON_COMPONENT.optional()

    override fun write(buffer: NetworkBuffer, value: RemoteSignedMessage) {
        val sender = value.sender

        buffer.write(NetworkBuffer.BYTE, FORMAT_VERSION)
        buffer.write(NetworkBuffer.UUID, sender.uuid)
        buffer.write(NetworkBuffer.STRING, sender.username)
        buffer.write(session, sender.session)
        buffer.write(NetworkBuffer.UUID, value.sessionId)
        buffer.write(NetworkBuffer.VAR_INT, value.index)
        buffer.write(signature, value.signature)
        buffer.write(NetworkBuffer.STRING, value.content)
        buffer.write(NetworkBuffer.LONG, value.timestamp.epochSecond)
        buffer.write(NetworkBuffer.INT, value.timestamp.nano)
        buffer.write(NetworkBuffer.LONG, value.salt)
        buffer.write(lastSeen, value.lastSeen)
        buffer.write(unsignedContent, value.unsignedContent)
    }

    override fun read(buffer: NetworkBuffer): RemoteSignedMessage {
        val version = buffer.read(NetworkBuffer.BYTE)
        require(version == FORMAT_VERSION) {
            "Unsupported RemoteSignedMessage format version $version"
        }

        val sender = RemoteChatSender(
            uuid = buffer.read(NetworkBuffer.UUID),
            username = buffer.read(NetworkBuffer.STRING),
            session = buffer.read(session),
        )

        return RemoteSignedMessage(
            sender = sender,
            sessionId = buffer.read(NetworkBuffer.UUID),
            index = buffer.read(NetworkBuffer.VAR_INT),
            signature = buffer.read(signature),
            content = buffer.read(NetworkBuffer.STRING),
            timestamp = Instant.ofEpochSecond(
                buffer.read(NetworkBuffer.LONG),
                buffer.read(NetworkBuffer.INT).toLong(),
            ),
            salt = buffer.read(NetworkBuffer.LONG),
            lastSeen = buffer.read(lastSeen),
            unsignedContent = buffer.read(unsignedContent),
        )
    }
}
