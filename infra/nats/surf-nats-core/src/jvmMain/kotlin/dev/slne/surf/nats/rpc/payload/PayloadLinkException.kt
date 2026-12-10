package dev.slne.surf.nats.rpc.payload

import dev.slne.surf.nats.InternalNatsApi
import java.io.Serial

/**
 * Thrown by [PayloadStore.resolve] for an offloaded payload that is a link object.
 *
 * surf-nats never writes links, and following one would load an object of any size. Another load
 * of the same payload fails the same way.
 */
@InternalNatsApi
internal class PayloadLinkException(message: String) : IllegalStateException(message) {
    companion object {
        @Serial
        private const val serialVersionUID: Long = -5715083221246776156L
    }
}
