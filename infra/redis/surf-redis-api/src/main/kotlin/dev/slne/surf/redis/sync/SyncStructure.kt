package dev.slne.surf.redis.sync

import org.jetbrains.annotations.ApiStatus
import kotlin.time.Duration

/**
 * Base contract for Redis-backed synchronization structures.
 *
 * A [SyncStructure] represents an object that maintains local state and keeps it in sync with
 * Redis. Implementations are created through the owning `RedisApi` during application startup,
 * which also initializes and disposes them.
 *
 * ## Identity
 * [id] is a logical identifier used by implementations to derive Redis keys and/or channels.
 *
 * ## TTL / heartbeat
 * [ttl] is used by implementations to refresh remote state periodically. A non-positive TTL may be
 * treated as "no TTL/heartbeat" depending on the implementation.
 *
 * ## Listeners
 * Structures deliver change events of type [L] to listeners registered with [addListener]. A
 * mutation yields the same type of event on the node that made it and on every other node.
 */
@ApiStatus.NonExtendable
interface SyncStructure<L> {

    /**
     * Logical structure identifier (used to derive Redis keys/channels).
     */
    val id: String

    /**
     * Time-to-live/heartbeat configuration used by the implementation.
     */
    val ttl: Duration

    /**
     * Registers a listener that is notified with change events of type [L] and returns its handle.
     *
     * Closing the handle unregisters the listener; closing it again has no effect. Each call
     * registers independently, so a function registered twice is invoked twice, and closing one
     * handle leaves the other registration in place. An event that is already being delivered when
     * the handle is closed may still reach the listener.
     *
     * ## Threading
     * - A mutation through a method without the `Remote` suffix notifies the listener
     *   synchronously on the calling thread, after the local view changed and before the write to
     *   Redis is issued.
     * - A `*Remote` mutation notifies on the thread that resumes the calling coroutine after Redis
     *   committed the write.
     * - A change made by another node notifies on a Redisson thread, in the order Redis recorded
     *   the changes.
     *
     * A listener must not block, and must hand the event over to the owning thread or dispatcher
     * before it touches state that belongs to one, such as the main thread of a server. An
     * exception thrown by a listener is logged; it reaches neither the mutating caller nor the
     * other listeners. A resynchronization that replaces the local view wholesale emits no
     * events.
     *
     * @return the handle that unregisters [listener] when closed
     */
    fun addListener(listener: (L) -> Unit): AutoCloseable
}
