package dev.slne.surf.redis.sync.list

/**
 * Returns the changes that turn [previous] into [current] when they are applied in their order.
 *
 * Two elements are equal when [encode] yields the same string for both. Apart from a common tail,
 * each element of [current] in turn keeps the next equal element of [previous] behind the last kept
 * one. The elements between two kept ones are reported as [SyncListChange.Updated] pairwise and the
 * surplus as [SyncListChange.RemovedAt] or [SyncListChange.Added]. The result is not always the
 * shortest possible one.
 */
internal fun <T : Any> syncListChanges(
    previous: List<T>,
    current: List<T>,
    encode: (T) -> String,
): Sequence<SyncListChange<T>> {
    return sequence {
        val previousEncodings = previous.map(encode)
        val currentEncodings = current.map(encode)
        val tailSize = commonTailSize(first = previousEncodings, second = currentEncodings)
        val previousEnd = previous.size - tailSize
        val currentEnd = current.size - tailSize
        val previousIndices = HashMap<String, ArrayDeque<Int>>()

        for (index in 0 until previousEnd) {
            previousIndices.getOrPut(previousEncodings[index]) { ArrayDeque() }.add(index)
        }

        var previousStart = 0
        var currentStart = 0

        for (currentIndex in 0 until currentEnd) {
            val candidates = previousIndices[currentEncodings[currentIndex]] ?: continue

            while (candidates.isNotEmpty() && candidates.first() < previousStart) {
                candidates.removeFirst()
            }

            val previousIndex = candidates.removeFirstOrNull() ?: continue

            yieldReplacement(
                index = currentStart,
                removed = previous.subList(previousStart, previousIndex),
                added = current.subList(currentStart, currentIndex),
            )
            previousStart = previousIndex + 1
            currentStart = currentIndex + 1
        }

        yieldReplacement(
            index = currentStart,
            removed = previous.subList(previousStart, previousEnd),
            added = current.subList(currentStart, currentEnd),
        )
    }
}

private fun commonTailSize(first: List<String>, second: List<String>): Int {
    val limit = minOf(first.size, second.size)
    var size = 0

    while (size < limit && first[first.lastIndex - size] == second[second.lastIndex - size]) {
        size++
    }

    return size
}

/**
 * Yields the changes that replace the elements [removed], which start at [index], with [added].
 */
private suspend fun <T : Any> SequenceScope<SyncListChange<T>>.yieldReplacement(
    index: Int,
    removed: List<T>,
    added: List<T>,
) {
    val updatedCount = minOf(removed.size, added.size)

    for (offset in 0 until updatedCount) {
        yield(SyncListChange.Updated(index + offset, new = added[offset], old = removed[offset]))
    }

    for (offset in updatedCount until removed.size) {
        yield(SyncListChange.RemovedAt(index + updatedCount, removed[offset]))
    }

    for (offset in updatedCount until added.size) {
        yield(SyncListChange.Added(index + offset, added[offset]))
    }
}
