package dev.slne.surf.redis.sync.map

/**
 * Change event emitted by [SyncMap] instances.
 */
sealed interface SyncMapChange<out K : Any, out V : Any> {
    /**
     * Emitted when a value is associated with [key].
     *
     * @param key the affected key
     * @param new the new value
     * @param old the previous value, or `null` if there was no mapping
     */
    data class Put<out K : Any, out V : Any>(
        val key: K,
        val new: V,
        val old: V?,
    ) : SyncMapChange<K, V>

    /**
     * Emitted when an entry is removed.
     *
     * @param key the affected key
     * @param removed the removed value
     */
    data class Removed<out K : Any, out V : Any>(val key: K, val removed: V) : SyncMapChange<K, V>

    /**
     * Emitted when the map is cleared.
     */
    data object Cleared : SyncMapChange<Nothing, Nothing>
}
