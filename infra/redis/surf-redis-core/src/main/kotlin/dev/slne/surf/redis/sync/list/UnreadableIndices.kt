package dev.slne.surf.redis.sync.list

/**
 * The Redis indices, in ascending order, of the elements that the local view of a [SyncListImpl]
 * leaves out because they cannot be decoded.
 *
 * Every index of the view translates to a Redis index through this. Not thread-safe; the list
 * guards it with the lock of its view.
 */
internal class UnreadableIndices {
    private val indices = ArrayList<Int>()

    /**
     * Returns the Redis index of the element at [viewIndex].
     */
    fun toRedisIndex(viewIndex: Int): Int {
        var redisIndex = viewIndex

        for (unreadable in indices) {
            if (unreadable > redisIndex) break

            redisIndex++
        }

        return redisIndex
    }

    /**
     * Returns the number of readable elements in front of [redisIndex], which is the view index of
     * a readable element there.
     */
    fun toViewIndex(redisIndex: Int): Int {
        val position = indices.binarySearch(redisIndex)
        val unreadableInFront = if (position >= 0) position else -position - 1

        return redisIndex - unreadableInFront
    }

    /**
     * Returns whether the view leaves out the element at [redisIndex].
     */
    operator fun contains(redisIndex: Int): Boolean {
        return indices.binarySearch(redisIndex) >= 0
    }

    /**
     * Records that an element was inserted at [redisIndex].
     */
    fun onInserted(redisIndex: Int) {
        for (position in indices.indices) {
            if (indices[position] >= redisIndex) {
                indices[position]++
            }
        }
    }

    /**
     * Records that the readable element at [redisIndex] was removed.
     */
    fun onRemoved(redisIndex: Int) {
        for (position in indices.indices) {
            if (indices[position] > redisIndex) {
                indices[position]--
            }
        }
    }

    /**
     * Takes over the indices of a snapshot, which are in ascending order.
     */
    fun replaceWith(snapshotIndices: List<Int>) {
        indices.clear()
        indices.addAll(snapshotIndices)
    }

    fun clear() {
        indices.clear()
    }
}
