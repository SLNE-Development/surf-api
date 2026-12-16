package dev.slne.surf.api.paper.nms.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import org.jetbrains.annotations.ApiStatus

/**
 * Handle of one registered packet handler.
 *
 * [close] removes exactly that handler. It is idempotent and may be called from any thread. A
 * dispatch that already started may still reach the handler.
 */
@NmsUseWithCaution
@ApiStatus.NonExtendable
interface PacketSubscription : AutoCloseable {

    /**
     * Removes the handler. Does nothing when it is already removed.
     */
    override fun close()
}
