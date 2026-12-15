package dev.slne.surf.nats.testing

import dev.slne.surf.nats.event.natsEventContext
import dev.slne.surf.nats.event.natsEventContextOrNull
import dev.slne.surf.nats.rpc.natsPersistentContext
import dev.slne.surf.nats.rpc.natsPersistentContextOrNull
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.*
import kotlin.time.Duration.Companion.seconds

class NatsTestingTest {

    @Test
    fun `builds a call timeout exception`() {
        val exception = NatsTesting.callTimeoutException(
            subject = "svc.place",
            timeout = 3.seconds,
        )

        assertEquals("svc.place", exception.subject)
        assertEquals(3.seconds, exception.timeout)
    }

    @Test
    fun `builds a no responders exception`() {
        val exception = NatsTesting.noRespondersException(subject = "svc.place")

        assertEquals("svc.place", exception.subject)
    }

    @Test
    fun `builds an event context with the given publisher metadata`() = runTest {
        val context = NatsTesting.eventContext(
            origin = "lobby@a1b2",
            isFromThisClient = true,
            eventId = "event-1",
        )

        withContext(context) {
            val current = natsEventContext()

            assertEquals("lobby@a1b2", current.origin)
            assertTrue(current.isFromThisClient)
            assertEquals("event-1", current.eventId)
        }
    }

    @Test
    fun `event context defaults describe an event from another client`() = runTest {
        withContext(NatsTesting.eventContext()) {
            val current = natsEventContext()

            assertNull(current.origin)
            assertFalse(current.isFromThisClient)
            assertNull(current.eventId)
        }

        assertNull(natsEventContextOrNull())
    }

    @Test
    fun `builds a persistent context with the given delivery metadata`() = runTest {
        val context = NatsTesting.persistentContext(messageId = "message-7", deliveryCount = 3)

        withContext(context) {
            val current = natsPersistentContext()

            assertEquals("message-7", current.messageId)
            assertEquals(3, current.deliveryCount)
        }
    }

    @Test
    fun `persistent context defaults to the first delivery`() = runTest {
        withContext(NatsTesting.persistentContext()) {
            assertEquals(1, natsPersistentContext().deliveryCount)
        }

        assertNull(natsPersistentContextOrNull())
    }
}
