package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.event.*
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A bus for handlers of synchronous events, in the order of their registration.
 */
class FakeSurfEventBus : SurfEventBus {

    private val handlers = CopyOnWriteArrayList<(SurfSyncEvent) -> Unit>()

    override fun <T : SurfSyncEvent> registerHandler(
        eventClass: Class<T>,
        priority: SurfEventPriority,
        ignoreCancelled: Boolean,
        handler: (T) -> Unit,
    ): SurfEventSubscription {
        val typed: (SurfSyncEvent) -> Unit = { event ->
            if (eventClass.isInstance(event)) {
                handler(eventClass.cast(event))
            }
        }
        handlers.add(typed)

        return object : SurfEventSubscription {
            override fun unsubscribe() {
                handlers.remove(typed)
            }
        }
    }

    override fun callSync(event: SurfSyncEvent): SurfSyncEvent {
        for (handler in handlers) {
            handler(event)
        }

        return event
    }

    override suspend fun callAsync(event: SurfAsyncEvent): SurfAsyncEvent {
        error("The NPC API fires no asynchronous event.")
    }

    override fun registerListeners(listener: Any) {
        error("The NPC contract registers no listener object.")
    }

    override fun unregisterListeners(listener: Any) {
        error("The NPC contract registers no listener object.")
    }

    override fun <T : SurfAsyncEvent> registerAsyncHandler(
        eventClass: Class<T>,
        priority: SurfEventPriority,
        ignoreCancelled: Boolean,
        handler: suspend (T) -> Unit,
    ): SurfEventSubscription {
        error("The NPC API fires no asynchronous event.")
    }
}
