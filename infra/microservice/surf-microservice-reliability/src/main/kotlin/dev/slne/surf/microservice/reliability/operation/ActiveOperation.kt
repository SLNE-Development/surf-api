package dev.slne.surf.microservice.reliability.operation

import dev.slne.surf.microservice.api.InternalMicroserviceApi
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Marks the coroutine of one handler run inside an atomic operation and collects the events the run
 * publishes.
 *
 * Child coroutines inherit it and may add events concurrently. After [complete], [add] fails, so an
 * event published after the handler returned is rejected instead of being dropped silently.
 */
@InternalMicroserviceApi
public class ActiveOperation : AbstractCoroutineContextElement(Key) {
    private val events = ArrayList<PendingEvent>()
    private var completed = false

    /**
     * Holds [event] until the outcome of the operation is known.
     *
     * @throws IllegalStateException if the handler run has ended
     */
    public fun add(event: PendingEvent) {
        synchronized(this) {
            check(!completed) {
                "The transactional handler returned; it can no longer publish events"
            }
            events.add(event)
        }
    }

    /**
     * Ends the handler run and returns its events in publish order.
     */
    public fun complete(): List<PendingEvent> {
        return synchronized(this) {
            completed = true
            events.toList()
        }
    }

    @InternalMicroserviceApi
    public companion object Key : CoroutineContext.Key<ActiveOperation>
}
