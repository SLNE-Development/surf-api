package dev.slne.surf.api.redis

import dev.slne.surf.redis.sync.list.SyncListChange
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * Checks, with two nodes on one Redis, which [SyncListChange] every kind of append produces.
 */
class SyncListChangeEventTest : SyncStructureTest() {

    @Test
    fun `a local and a remote append produce the same event`() = runTest {
        val listId = "append-" + UUID.randomUUID()
        val writer = syncList(listId, node("writer"))
        val reader = syncList(listId, node("reader"))
        val writerChanges = writer.record()
        val readerChanges = reader.record()

        writer.add("first")
        assertBothSee(SyncListChange.Added(0, "first"), writerChanges, readerChanges)

        writer.addAndAwait("second")
        assertBothSee(SyncListChange.Added(1, "second"), writerChanges, readerChanges)

        writer.addRemote("third")
        assertBothSee(SyncListChange.Added(2, "third"), writerChanges, readerChanges)

        reader.add("fourth")
        assertBothSee(SyncListChange.Added(3, "fourth"), writerChanges, readerChanges)
    }

    @Test
    fun `clearing the list delivers the Cleared object on both nodes`() = runTest {
        val listId = "clear-" + UUID.randomUUID()
        val writer = syncList(listId, node("writer"))
        val reader = syncList(listId, node("reader"))
        val writerChanges = writer.record()
        val readerChanges = reader.record()

        writer.add("first")
        writerChanges.next()
        readerChanges.next()

        writer.clear()

        assertSame(SyncListChange.Cleared, writerChanges.next().change)
        assertSame(SyncListChange.Cleared, readerChanges.next().change)
    }

    private fun assertBothSee(
        expected: SyncListChange<String>,
        writerChanges: Deliveries<SyncListChange<String>>,
        readerChanges: Deliveries<SyncListChange<String>>,
    ) {
        assertEquals(expected, writerChanges.next().change, "writer")
        assertEquals(expected, readerChanges.next().change, "reader")
        writerChanges.assertNoMore()
        readerChanges.assertNoMore()
    }
}
