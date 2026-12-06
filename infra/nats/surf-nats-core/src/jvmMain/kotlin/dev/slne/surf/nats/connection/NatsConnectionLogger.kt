package dev.slne.surf.nats.connection

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.nats.InternalNatsApi
import dev.slne.surf.nats.runtime.ConnectRules
import io.nats.client.Connection
import io.nats.client.ConnectionListener

/**
 * Logs every connection event of the NATS connection with the server it concerns.
 *
 * A disconnect has no connected server any more, so it names the last one that was connected. The
 * user-info of the server URL is masked.
 */
@InternalNatsApi
internal class NatsConnectionLogger : ConnectionListener {

    private val log = logger()

    @Volatile
    private var lastConnectedUrl: String? = null

    @Deprecated("Deprecated in Java")
    override fun connectionEvent(
        conn: Connection?,
        type: ConnectionListener.Events?,
    ) {
        // No-OP — old method
    }

    override fun connectionEvent(
        conn: Connection,
        type: ConnectionListener.Events,
        time: Long?,
        uriDetails: String?,
    ) {
        val url = conn.connectedUrl?.also { lastConnectedUrl = it } ?: lastConnectedUrl
        val at = if (type == ConnectionListener.Events.DISCONNECTED) {
            log.atWarning()
        } else {
            log.atInfo()
        }

        at.log("NATS connection %s: %s", type.event, url?.let(ConnectRules::maskUserInfo))
    }
}
