package dev.slne.surf.redis.sync.list

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.fail

/**
 * Verifies the changes a resync of a `SyncList` reports between the view it replaces and the
 * snapshot.
 */
class SyncListChangesTest {

    @Test
    fun `applying the changes in order turns the previous list into the current one`() {
        val lists = listsUpTo(MAX_SIZE)

        for (previous in lists) {
            for (current in lists) {
                val changes = changesBetween(previous = previous, current = current)

                assertEquals(
                    expected = current,
                    actual = apply(changes, previous),
                    message = "$previous to $current: $changes",
                )
            }
        }
    }

    @Test
    fun `an unchanged list yields no change`() {
        val list = listOf(1, 2, 2)

        assertEquals(
            expected = emptyList(),
            actual = changesBetween(previous = list, current = list),
        )
    }

    @Test
    fun `a removed head and an appended element keep the elements between them`() {
        assertEquals(
            expected = listOf(
                SyncListChange.RemovedAt(index = 0, removed = 1),
                SyncListChange.Added(index = 3, element = 5),
            ),
            actual = changesBetween(previous = listOf(1, 2, 3, 4), current = listOf(2, 3, 4, 5)),
        )
    }

    @Test
    fun `a replaced element is updated although its new value occurs further back`() {
        assertEquals(
            expected = listOf(SyncListChange.Updated(index = 0, new = 3, old = 1)),
            actual = changesBetween(previous = listOf(1, 2, 3), current = listOf(3, 2, 3)),
        )
    }

    private fun changesBetween(previous: List<Int>, current: List<Int>): List<SyncListChange<Int>> {
        return syncListChanges(previous = previous, current = current, encode = Int::toString)
            .toList()
    }

    private fun apply(changes: List<SyncListChange<Int>>, previous: List<Int>): List<Int> {
        val view = ArrayList(previous)

        for (change in changes) {
            when (change) {
                is SyncListChange.Added -> view.add(change.index, change.element)
                is SyncListChange.RemovedAt -> {
                    assertEquals(expected = change.removed, actual = view.removeAt(change.index))
                }

                is SyncListChange.Updated -> {
                    assertEquals(expected = change.old, actual = view.set(change.index, change.new))
                }

                else -> fail("Unexpected change $change")
            }
        }

        return view
    }

    /**
     * Returns every list of at most [maxSize] elements out of three values.
     */
    private fun listsUpTo(maxSize: Int): List<List<Int>> {
        var longest = listOf(emptyList<Int>())
        val lists = ArrayList(longest)

        repeat(maxSize) {
            longest = longest.flatMap { list -> listOf(list + 1, list + 2, list + 3) }
            lists.addAll(longest)
        }

        return lists
    }

    private companion object {
        const val MAX_SIZE = 4
    }
}
