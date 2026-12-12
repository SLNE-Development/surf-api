package dev.slne.surf.nats.js.client

import dev.slne.surf.nats.protocol.ProtocolDefaults
import dev.slne.surf.nats.runtime.RuntimeDefaults
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Runtime values of the JS client next to the shared [RuntimeDefaults]. Only tests change the
 * `var`s.
 */
internal object JsRuntimeDefaults {
    /**
     * Bound for running listener handlers in `close()`, the default drain timeout of the JVM
     * client.
     */
    var drainTimeout: Duration = RuntimeDefaults.DRAIN_TIMEOUT_SECONDS.seconds

    /**
     * Time after a presence query during which an `ALL_INSTANCES` call with an answer does not end
     * early, so the instances can announce themselves first. Same as the JVM client.
     */
    var presenceWarmup: Duration = 1.seconds

    /**
     * Timeout of one JetStream publish attempt, or `null` for the nats.js default.
     */
    var jetStreamPublishTimeout: Duration? = null

    /**
     * Largest body in bytes that the client sends or loads through the object store.
     */
    var maxOffloadedPayloadBytes: Long = ProtocolDefaults.MAX_OFFLOADED_PAYLOAD_BYTES.toLong()
}
