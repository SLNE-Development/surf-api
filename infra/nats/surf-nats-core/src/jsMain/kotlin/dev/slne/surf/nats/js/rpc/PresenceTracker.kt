package dev.slne.surf.nats.js.rpc

import dev.slne.surf.nats.js.client.JsRuntimeDefaults
import dev.slne.surf.nats.js.client.NatsClientImpl
import dev.slne.surf.nats.js.codec.NatsHeaders
import dev.slne.surf.nats.js.codec.header
import dev.slne.surf.nats.js.external.nats.core.Msg
import dev.slne.surf.nats.js.external.nats.core.NatsPublishOptions
import dev.slne.surf.nats.js.external.nats.core.SubscriptionOptions
import dev.slne.surf.nats.protocol.ProtocolDefaults
import dev.slne.surf.nats.protocol.ProtocolHeaders
import js.iterable.asFlow
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Tracks the live responder instances of a service, so an `ALL_INSTANCES` call with an answer can
 * end once every instance has answered. Follows the JVM `PresenceTracker`.
 *
 * Instances are identified by `Surf-Origin`. A `join` or `beat` keeps an instance for
 * [ProtocolDefaults.PRESENCE_TTL_SECONDS], and a `leave` removes it. [start] and every reconnect of
 * the connection query all instances and open a warm-up of [JsRuntimeDefaults.presenceWarmup],
 * during which [allAnswered] returns `false`.
 */
internal class PresenceTracker(
    private val client: NatsClientImpl,
    private val subject: String,
) {
    private val members = HashMap<String, TimeSource.Monotonic.ValueTimeMark>()
    private var warmUntil = TimeSource.Monotonic.markNow()

    /**
     * Subscribes to the presence subject, queries the instances and queries them again after each
     * reconnect. Runs once per tracker.
     */
    fun start() {
        client.connection.subscribe(
            subject,
            SubscriptionOptions(
                callback = { error, message ->
                    if (error == null) {
                        onMessage(message)
                    } else {
                        client.logger.warn("Presence subscription on $subject failed", error)
                    }
                },
            ),
        )
        client.clientScope.launch(CoroutineName("surf-nats/${client.name}/presence")) {
            client.connection.status()
                .asFlow()
                .collect { status ->
                    if (status.type == "reconnect") {
                        query()
                    }
                }
        }
        query()
    }

    fun seen(origin: String) {
        members[origin] = TimeSource.Monotonic.markNow() + PRESENCE_TTL
    }

    /**
     * Returns whether every live instance is in [answered]. Returns `false` during the warm-up and
     * while no instance is known.
     *
     * Callers check this after each reply, so an instance that leaves while a call waits does not
     * end the call.
     */
    fun allAnswered(answered: Set<String>): Boolean {
        if (warmUntil.hasNotPassedNow()) return false

        members.values.removeAll { expiry -> expiry.hasPassedNow() }

        return members.isNotEmpty() && answered.containsAll(members.keys)
    }

    private fun onMessage(message: Msg) {
        val origin = message.header(ProtocolHeaders.ORIGIN) ?: return

        when (message.header(ProtocolHeaders.PRESENCE)) {
            ProtocolHeaders.PRESENCE_JOIN, ProtocolHeaders.PRESENCE_BEAT -> seen(origin)
            ProtocolHeaders.PRESENCE_LEAVE -> members.remove(origin)
        }
    }

    private fun query() {
        warmUntil = TimeSource.Monotonic.markNow() + JsRuntimeDefaults.presenceWarmup

        try {
            val headers = client.headers()
            headers.set(ProtocolHeaders.PRESENCE, ProtocolHeaders.PRESENCE_QUERY)
            client.connection.publish(
                subject,
                NatsHeaders.EMPTY_BODY,
                NatsPublishOptions(headers = headers),
            )
        } catch (e: Throwable) {
            client.logger.debug("Failed to publish presence 'query' on $subject", e)
        }
    }

    private companion object {
        val PRESENCE_TTL = ProtocolDefaults.PRESENCE_TTL_SECONDS.seconds
    }
}
