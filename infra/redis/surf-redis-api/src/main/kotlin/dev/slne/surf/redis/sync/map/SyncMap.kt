package dev.slne.surf.redis.sync.map

import dev.slne.surf.redis.sync.SyncStructure
import org.jetbrains.annotations.ApiStatus
import kotlin.time.Duration.Companion.minutes

/**
 * Replicated in-memory map synchronized across Redis-connected nodes.
 *
 * A [SyncMap] exposes a local map-like view and propagates mutations through Redis so that other
 * nodes can observe and apply changes.
 *
 * Consumers should treat this structure as eventually consistent: updates may arrive later on other
 * nodes, and remote updates may overwrite the local state.
 *
 * ## Access
 * - [snapshot] returns a copy of the current local contents.
 * - [get], [containsKey], [size], [isEmpty] operate on the local view.
 * - [put], [remove], [removeIf] and [clear] mutate the local view and propagate changes via Redis.
 *
 * ## Remote access
 * The `*Remote` methods bypass the eventually consistent local view and operate on the committed
 * Redis state. Point reads leave the local view untouched.
 * [snapshotRemote] requests a resync when Redis is ahead of the local view. Mutations are applied
 * atomically in Redis first and report what Redis observed; the local view is updated afterward
 * and listeners are notified as for any other change.
 *
 * ## Listeners
 * Listeners registered via [SyncStructure.addListener] receive [SyncMapChange] events for changes.
 * [SyncStructure.addListener] lists the threads that invoke them.
 */
@ApiStatus.NonExtendable
interface SyncMap<K : Any, V : Any> : SyncStructure<SyncMapChange<K, V>> {

    companion object {
        /**
         * Default TTL configuration used by implementations when creating a [SyncMap].
         */
        val DEFAULT_TTL = 5.minutes
    }

    /**
     * Returns a copy of the current local contents.
     *
     * The returned map is a snapshot and will not reflect future updates.
     */
    fun snapshot(): HashMap<K, V>

    /**
     * @return the current local entry count
     */
    fun size(): Int

    /**
     * @return `true` if the local map is empty
     */
    fun isEmpty(): Boolean

    /**
     * Returns the value associated with [key] in the local map, or `null` if absent.
     */
    operator fun get(key: K): V?

    /**
     * Checks whether [key] is present in the local map.
     */
    fun containsKey(key: K): Boolean

    /**
     * Convenience operator for [containsKey].
     */
    operator fun contains(key: K): Boolean = containsKey(key)

    /**
     * Associates [value] with [key] in the local map and propagates the change through Redis.
     *
     * @return the previous value associated with [key], or `null` if there was no mapping
     */
    fun put(key: K, value: V): V?

    /**
     * Associates [value] with [key] locally and waits until the mutation has been committed to
     * Redis.
     *
     * This does not wait for other Redis-connected nodes to apply the corresponding stream event.
     */
    suspend fun putAndAwait(key: K, value: V): V?

    /**
     * Convenience operator for [put].
     */
    operator fun set(key: K, value: V): V? = put(key, value)

    /**
     * Removes the mapping for [key] from the local map and propagates the change through Redis.
     *
     * @return the previously associated value, or `null` if there was no mapping
     */
    fun remove(key: K): V?

    /**
     * Removes [key] locally and waits until the mutation has been committed to Redis.
     *
     * @return the previously associated local value, or `null` if there was no local mapping
     */
    suspend fun removeAndAwait(key: K): V?

    /**
     * Removes all entries that match [predicate] and propagates the change through Redis.
     *
     * The propagation strategy is implementation-defined. Callers should assume that other nodes
     * will eventually converge to the same resulting map.
     *
     * @return `true` if any entries were removed locally, `false` otherwise
     */
    fun removeIf(predicate: (K, V) -> Boolean): Boolean

    /**
     * Removes all locally matching entries and waits until the batched Redis mutation has
     * completed.
     */
    suspend fun removeIfAndAwait(predicate: (K, V) -> Boolean): Boolean

    /**
     * Clears the local map and propagates the change through Redis.
     *
     * If the local map is already empty, this method is a no-op.
     */
    fun clear()

    /**
     * Clears the local map and waits until the clear has been committed to Redis.
     */
    suspend fun clearAndAwait()

    /**
     * Reads [key] directly from Redis, bypassing the eventually consistent local view.
     *
     * Use this for correctness-critical reads where observing the latest committed Redis state
     * matters.
     */
    suspend fun getRemote(key: K): V?

    /**
     * Checks whether [key] is present in Redis, bypassing the local view.
     */
    suspend fun containsKeyRemote(key: K): Boolean

    /**
     * Returns the entry count in Redis, bypassing the local view.
     */
    suspend fun sizeRemote(): Int

    /**
     * Returns a copy of the committed Redis contents.
     *
     * The local view is left unchanged. When Redis is ahead of it, a resync is requested, which
     * replaces the view later, so [snapshot] right after this function may still return the older
     * contents.
     */
    suspend fun snapshotRemote(): HashMap<K, V>

    /**
     * Associates [value] with [key] in Redis and returns the value Redis held before.
     *
     * @return the previous Redis value, or `null` if there was no mapping
     */
    suspend fun putRemote(key: K, value: V): V?

    /**
     * Associates [value] with [key] in Redis only if Redis holds no mapping for [key].
     *
     * @return the existing Redis value if the mapping was not changed, or `null` if [value] was
     * stored
     */
    suspend fun putIfAbsentRemote(key: K, value: V): V?

    /**
     * Removes the mapping for [key] from Redis and returns the value Redis held.
     *
     * @return the removed Redis value, or `null` if there was no mapping
     */
    suspend fun removeRemote(key: K): V?

    /**
     * Replaces [expectedValue] with [newValue] in Redis only if Redis still contains exactly
     * [expectedValue] for [key].
     *
     * @return `true` if the Redis value matched and was replaced
     */
    suspend fun replaceIfEqualsRemote(key: K, expectedValue: V, newValue: V): Boolean

    /**
     * Removes [key] from Redis only if Redis still contains exactly [expectedValue].
     *
     * @return `true` if the Redis value matched and was removed
     */
    suspend fun removeIfEqualsRemote(key: K, expectedValue: V): Boolean

    /**
     * Clears the Redis map regardless of the local view and waits until the clear has been
     * committed.
     *
     * Unlike [clearAndAwait], this is not skipped when the local view is already empty.
     */
    suspend fun clearRemote()

    /**
     * Atomically recomputes the mapping for [key] from the committed Redis value.
     *
     * Implemented as a compare-and-set loop that retries without bound while other nodes modify the
     * key concurrently.
     *
     * @param remapping receives the current Redis value or `null` and returns the new value, where
     *   `null` removes the mapping; it must be side-effect free and may be invoked more than once.
     * @return the new value associated with [key], or `null` if the mapping was removed or absent
     */
    suspend fun computeRemote(key: K, remapping: (K, V?) -> V?): V?
}
