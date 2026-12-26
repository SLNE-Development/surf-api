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
 *
 * ## Delivery
 * A write wakes the other nodes over Redis Pub/Sub, and they read it at once. A wakeup can get
 * lost, for example while a node reconnects. The node then reads the change with its next fallback
 * read, up to 15 seconds later, and shows the old state until then.
 *
 * ## Resync
 * A structure resyncs when its local view may differ from Redis: it replaces the view with a fresh
 * snapshot and then delivers the difference between the two to its listeners, as events of type
 * [L]. The events describe how the view changed, not which mutations Redis ran:
 *
 * - A change that was undone between the two states yields no event.
 * - A value or element whose encoding did not change yields no event.
 * - Each removed element or entry is reported on its own, never as `Cleared`.
 *
 * The first load of a structure, while its `RedisApi` connects, delivers no events.
 *
 * ## Unreadable values
 * A stored value that cannot be decoded, for example one written by another version of its class,
 * does not fail the structure: the first load and every resync log it and leave it out of the local
 * view, and a [dev.slne.surf.redis.sync.value.SyncValue] reads as its default value, also through
 * `getRemote`. The value stays in Redis. An unreadable value of a
 * [dev.slne.surf.redis.sync.value.SyncValue] matches no expected value of `compareAndSetRemote`,
 * not even the default value; `set`, `setAndAwait` and `getAndSetRemote` replace it.
 *
 * Every other `*Remote` method that returns one stored value throws when it cannot decode it.
 * `putRemote`, `setRemote`, `removeRemote`, `removeAtRemote` and `getAndSetRemote` have committed
 * their write by then, whereas `putIfAbsentRemote`, `computeRemote`, `updateAndGetRemote` and
 * `getAndUpdateRemote` throw without writing.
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
     * - A resync notifies on a Redisson thread.
     *
     * Events of a mutation on this node and events that another thread delivers at the same time,
     * those of a resync included, have no guaranteed order relative to each other, so a listener
     * that needs the current state reads the structure.
     *
     * A listener must not block, and must hand the event over to the owning thread or dispatcher
     * before it touches state that belongs to one, such as the main thread of a server. An
     * exception thrown by a listener is logged; it reaches neither the mutating caller nor the
     * other listeners.
     *
     * @return the handle that unregisters [listener] when closed
     */
    fun addListener(listener: (L) -> Unit): AutoCloseable
}
