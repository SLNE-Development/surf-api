package dev.slne.surf.api.event

import org.jetbrains.annotations.ApiStatus

/**
 * Handle of one handler registered through [SurfEventBus.registerHandler],
 * [SurfEventBus.registerAsyncHandler], [on] or [onAsync].
 *
 * [unsubscribe] removes exactly that handler and no other. It is idempotent and may be called from
 * any thread. A dispatch that already started may still reach the handler.
 *
 * The bus keeps the handler, and the classes of the plugin that registered it, alive until the
 * subscription is unsubscribed or closed.
 */
@ApiStatus.NonExtendable
interface SurfEventSubscription : AutoCloseable {

    /**
     * Removes the handler from the bus. Does nothing when it is already removed.
     */
    fun unsubscribe()

    /**
     * Equivalent to [unsubscribe].
     */
    override fun close() {
        unsubscribe()
    }
}
