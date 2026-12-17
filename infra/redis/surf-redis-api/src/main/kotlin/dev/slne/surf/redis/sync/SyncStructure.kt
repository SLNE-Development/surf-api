package dev.slne.surf.redis.sync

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
 * Structures expose a lightweight listener mechanism to deliver change events of type [L] to
 * consumers. Listener invocation and threading are implementation-defined.
 */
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
     * Registers a listener that will be notified with change events of type [L].
     */
    fun addListener(listener: (L) -> Unit)

    /**
     * Removes a previously registered [listener].
     */
    fun removeListener(listener: (L) -> Unit)
}
