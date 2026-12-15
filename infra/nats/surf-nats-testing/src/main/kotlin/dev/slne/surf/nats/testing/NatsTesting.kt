@file:OptIn(InternalNatsApi::class)

package dev.slne.surf.nats.testing

import dev.slne.surf.nats.InternalNatsApi
import dev.slne.surf.nats.event.NatsEventContext
import dev.slne.surf.nats.rpc.NatsCallTimeoutException
import dev.slne.surf.nats.rpc.NatsNoRespondersException
import dev.slne.surf.nats.rpc.NatsPersistentContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Builds the surf-nats exceptions and contexts whose constructors are internal API.
 *
 * Tests use them to drive code that reacts to a failed call or reads publisher or delivery
 * metadata, without a NATS server. A context is a coroutine context element: run the code under
 * test inside `withContext(context)`.
 *
 * ```kotlin
 * val context = NatsTesting.persistentContext(deliveryCount = 2)
 * withContext(context) { handler.place(request) }
 * ```
 */
public object NatsTesting {
    private const val DEFAULT_SUBJECT = "test.subject"
    private const val DEFAULT_MESSAGE_ID = "test-message"
    private val DEFAULT_TIMEOUT = 5.seconds

    /**
     * Creates the exception a call throws when no response or storage confirmation arrives in time.
     *
     * @param subject the subject addressed by the call
     * @param timeout the timeout used for the call
     */
    public fun callTimeoutException(
        subject: String = DEFAULT_SUBJECT,
        timeout: Duration = DEFAULT_TIMEOUT,
    ): NatsCallTimeoutException {
        return NatsCallTimeoutException(subject, timeout)
    }

    /**
     * Creates the exception a call throws when no instance serves a non-persistent method.
     *
     * @param subject the subject addressed by the call
     */
    public fun noRespondersException(subject: String = DEFAULT_SUBJECT): NatsNoRespondersException {
        return NatsNoRespondersException(subject)
    }

    /**
     * Creates the context a listener of a published event runs in.
     *
     * The defaults describe an event of another client that carries neither an origin nor an event
     * id.
     *
     * @param origin the publisher's identity as `client@instanceId`, or `null` if it supplied none
     * @param isFromThisClient whether this client published the event
     * @param eventId the identity of the logical event, or `null` if the publisher sent none
     */
    public fun eventContext(
        origin: String? = null,
        isFromThisClient: Boolean = false,
        eventId: String? = null,
    ): NatsEventContext {
        return NatsEventContext(origin, isFromThisClient, eventId)
    }

    /**
     * Creates the context a persistent service handler runs in.
     *
     * @param messageId the message identity, stable across redeliveries
     * @param deliveryCount how many times the message was delivered, starting at one
     */
    public fun persistentContext(
        messageId: String = DEFAULT_MESSAGE_ID,
        deliveryCount: Long = 1,
    ): NatsPersistentContext {
        return NatsPersistentContext(messageId, deliveryCount)
    }
}
