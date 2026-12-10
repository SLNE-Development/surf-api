package dev.slne.surf.nats.rpc.payload

import dev.slne.surf.nats.InternalNatsApi
import java.io.Serial

/**
 * Thrown by [PayloadStore.resolve] for an offloaded payload above the size limit.
 *
 * Another load of the same payload fails the same way.
 */
@InternalNatsApi
internal class PayloadTooLargeException(message: String) : IllegalStateException(message) {
    companion object {
        @Serial
        private const val serialVersionUID: Long = -5057664737396893685L
    }
}
