package dev.slne.surf.redis.sync.value

/**
 * Change event emitted by [SyncValue] instances.
 */
sealed interface SyncValueChange<out E : Any> {
    /**
     * Emitted when the value changes.
     *
     * @param new the new value after the update
     * @param old the previous value before the update
     */
    data class Updated<out E : Any>(val new: E, val old: E) : SyncValueChange<E>
}
