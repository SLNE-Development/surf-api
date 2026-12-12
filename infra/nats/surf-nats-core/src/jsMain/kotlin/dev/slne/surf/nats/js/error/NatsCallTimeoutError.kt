@file:OptIn(ExperimentalJsExport::class)

package dev.slne.surf.nats.js.error

import dev.slne.surf.nats.rpc.NatsRpcMessages
import kotlin.time.Duration.Companion.milliseconds

/**
 * Thrown when a call received no response, or for a persistent method no storage confirmation from
 * JetStream, within [timeoutMs].
 *
 * `callAnswer` throws it when a running instance had not answered at the timeout and none gave a
 * known answer.
 *
 * @property subject the subject of the called method
 * @property timeoutMs the timeout of the call in milliseconds
 */
@JsExport
class NatsCallTimeoutError internal constructor(
    val subject: String,
    val timeoutMs: Int,
) : NatsRpcError(NatsRpcMessages.callTimeout(subject, timeoutMs.milliseconds))
