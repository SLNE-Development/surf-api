package dev.slne.surf.redis.sync.list

/**
 * Change event emitted by [SyncList] instances.
 */
sealed interface SyncListChange<out E> {

    /**
     * Emitted when an element is appended to the list at [index], on every node and for every kind
     * of append.
     *
     * A resync also emits it for an element it inserts, whose [index] then need not be the last.
     */
    data class Added<out E>(val index: Int, val element: E) : SyncListChange<E>

    /**
     * Emitted when an element is removed from the list.
     */
    data class Removed<out E>(val removed: E) : SyncListChange<E>

    /**
     * Emitted when an element at [index] is removed.
     */
    data class RemovedAt<out E>(val index: Int, val removed: E) : SyncListChange<E>

    /**
     * Emitted when an element at [index] is replaced.
     *
     * @param new the new element
     * @param old the previous element
     */
    data class Updated<out E>(val index: Int, val new: E, val old: E) : SyncListChange<E>

    /**
     * Emitted when the list is cleared.
     */
    data object Cleared : SyncListChange<Nothing>
}
