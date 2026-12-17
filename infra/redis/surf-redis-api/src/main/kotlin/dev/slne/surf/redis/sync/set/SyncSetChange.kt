package dev.slne.surf.redis.sync.set

/**
 * Change event emitted by [SyncSet] instances.
 */
sealed interface SyncSetChange<out E : Any> {
    /**
     * Emitted when an element is added.
     */
    data class Added<out E : Any>(val element: E) : SyncSetChange<E>

    /**
     * Emitted when an element is removed.
     */
    data class Removed<out E : Any>(val element: E) : SyncSetChange<E>

    /**
     * Emitted when the set is cleared.
     */
    data object Cleared : SyncSetChange<Nothing>
}
