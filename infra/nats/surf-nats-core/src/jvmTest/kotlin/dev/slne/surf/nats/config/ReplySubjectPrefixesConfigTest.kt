package dev.slne.surf.nats.config

import kotlin.test.*

class ReplySubjectPrefixesConfigTest {

    @Test
    fun `prefixes default to the inbox prefix`() {
        assertEquals(listOf("_INBOX."), NatsConfig().replySubjectPrefixes)
    }

    @Test
    fun `default allows inbox subjects only`() {
        val config = NatsConfig()

        assertTrue(config.allowsReplySubject("_INBOX.4ZQ8XGJ3W2SE1OP0V5Y7AB"))
        assertTrue(config.allowsReplySubject("_INBOX.abc.def"))
        assertFalse(config.allowsReplySubject("billing.replies.1"))
        assertFalse(config.allowsReplySubject("_INBOX"))
        assertFalse(config.allowsReplySubject("_inbox.abc"))
        assertFalse(config.allowsReplySubject("x._INBOX.abc"))
    }

    @Test
    fun `configured prefixes replace the default`() {
        val config = NatsConfig(replySubjectPrefixes = listOf("billing.replies.", "audit."))

        assertTrue(config.allowsReplySubject("billing.replies.1"))
        assertTrue(config.allowsReplySubject("audit.x"))
        assertFalse(config.allowsReplySubject("_INBOX.abc"))
    }

    @Test
    fun `no prefixes allow no reply subject`() {
        val config = NatsConfig(replySubjectPrefixes = emptyList())

        assertFalse(config.allowsReplySubject("_INBOX.abc"))
    }

    @Test
    fun `blank prefix fails validation`() {
        for (prefix in listOf("", " ")) {
            val config = NatsConfig(replySubjectPrefixes = listOf("_INBOX.", prefix))

            assertFailsWith<IllegalStateException> { config.validate() }
        }
    }

    @Test
    fun `default prefixes pass validation`() {
        NatsConfig().validate()
    }
}
