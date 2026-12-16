package dev.slne.surf.api.minestom.chat

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.TextDecoration
import net.minestom.server.crypto.ChatSession
import net.minestom.server.crypto.MessageSignature
import net.minestom.server.crypto.PlayerPublicKey
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.time.Instant
import java.util.*

class RemoteSignedMessageTest {

    private val senderUuid = UUID.fromString("00000000-0000-0000-0000-0000000000a1")
    private val sessionId = UUID.fromString("00000000-0000-0000-0000-0000000000b2")

    private val session = ChatSession(
        sessionId,
        PlayerPublicKey(
            Instant.ofEpochMilli(1_800_000_000_000),
            generateRsaKeyPair().public,
            ByteArray(32) { it.toByte() },
        ),
    )

    private fun generateRsaKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("RSA")
        generator.initialize(2048)

        return generator.generateKeyPair()
    }

    private fun signature(seed: Int): MessageSignature {
        return MessageSignature(ByteArray(256) { (it + seed).toByte() })
    }

    private fun signedMessage(
        sender: RemoteChatSender = RemoteChatSender(senderUuid, "Notch", session = session),
        sessionId: UUID = this.sessionId,
        index: Int = 3,
        signature: MessageSignature? = signature(1),
        content: String = "hello",
        timestamp: Instant = Instant.ofEpochMilli(1_700_000_000_123),
        salt: Long = 4242L,
        lastSeen: List<MessageSignature> = listOf(signature(2), signature(3)),
        unsignedContent: Component? = Component.text("hi", NamedTextColor.RED)
            .decorate(TextDecoration.BOLD),
    ): RemoteSignedMessage {
        return RemoteSignedMessage(
            sender = sender,
            sessionId = sessionId,
            index = index,
            signature = signature,
            content = content,
            timestamp = timestamp,
            salt = salt,
            lastSeen = lastSeen,
            unsignedContent = unsignedContent,
        )
    }

    private fun unsignedMessage(): RemoteSignedMessage {
        return signedMessage(
            sender = RemoteChatSender(senderUuid, "Notch", session = null),
            sessionId = UUID(0L, 0L),
            signature = null,
            lastSeen = emptyList(),
            unsignedContent = null,
        )
    }

    @Test
    fun `an encoded signed message decodes to an equal message`() {
        val message = signedMessage()

        val decoded = RemoteSignedMessage.decode(message.encode())

        assertEquals(message, decoded)
        assertEquals(message.hashCode(), decoded.hashCode())
    }

    @Test
    fun `an encoded unsigned message decodes to an equal message`() {
        val message = unsignedMessage()

        val decoded = RemoteSignedMessage.decode(message.encode())

        assertEquals(message, decoded)
        assertNull(decoded.signature)
        assertNull(decoded.sender.session)
    }

    @Test
    fun `a message keeps the timestamp below a millisecond`() {
        val message = signedMessage(timestamp = Instant.ofEpochSecond(1_700_000_000, 123_456_789))

        assertEquals(message, RemoteSignedMessage.decode(message.encode()))
    }

    @Test
    fun `messages that differ in one field are not equal`() {
        val message = signedMessage()

        val variants = listOf(
            signedMessage(sender = RemoteChatSender(UUID(0L, 2L), "Notch", session = session)),
            signedMessage(sender = RemoteChatSender(senderUuid, "Jeb", session = session)),
            signedMessage(sender = RemoteChatSender(senderUuid, "Notch", session = null)),
            signedMessage(sessionId = UUID(0L, 1L)),
            signedMessage(index = 4),
            signedMessage(signature = signature(9)),
            signedMessage(signature = null),
            signedMessage(content = "bye"),
            signedMessage(timestamp = Instant.ofEpochMilli(1_700_000_000_124)),
            signedMessage(salt = 4243L),
            signedMessage(lastSeen = listOf(signature(2))),
            signedMessage(unsignedContent = null),
            signedMessage(unsignedContent = Component.text("hi")),
        )

        for (variant in variants) {
            assertNotEquals(message, variant)
            assertNotEquals(message, RemoteSignedMessage.decode(variant.encode()))
        }
    }

    @Test
    fun `a message of another format version is rejected`() {
        val bytes = signedMessage().encode()
        bytes[0] = Byte.MAX_VALUE

        assertThrows(IllegalArgumentException::class.java) {
            RemoteSignedMessage.decode(bytes)
        }
    }

    @Test
    fun `truncated bytes are rejected`() {
        val bytes = signedMessage().encode()

        for (length in listOf(0, 1, bytes.size / 2, bytes.size - 1)) {
            assertThrows(IllegalArgumentException::class.java) {
                RemoteSignedMessage.decode(bytes.copyOf(length))
            }
        }
    }

    @Test
    fun `bytes after the message are rejected`() {
        val bytes = signedMessage().encode() + byteArrayOf(0)

        assertThrows(IllegalArgumentException::class.java) {
            RemoteSignedMessage.decode(bytes)
        }
    }
}
