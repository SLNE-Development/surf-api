package dev.slne.surf.api.redis

import dev.slne.surf.redis.sync.map.SyncMapChange
import dev.slne.surf.redis.sync.set.SyncSetChange
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import java.util.*
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Checks the contract of [dev.slne.surf.redis.sync.SyncStructure.addListener]: the handle, the
 * delivery thread and the events of the `*Remote` compare operations.
 */
class SyncListenerContractTest : SyncStructureTest() {

    @Test
    fun `closing the handle stops the delivery and closing it again is harmless`() = runTest {
        val set = syncSet("handle-" + UUID.randomUUID(), node("writer"))
        val received = ArrayList<SyncSetChange<String>>()
        val handle = set.addListener { change -> received.add(change) }

        set.add("a")
        handle.close()
        handle.close()
        set.add("b")

        assertEquals(listOf<SyncSetChange<String>>(SyncSetChange.Added("a")), received)
    }

    @Test
    fun `a function registered twice is invoked twice and closes per handle`() = runTest {
        val set = syncSet("twice-" + UUID.randomUUID(), node("writer"))
        val received = ArrayList<SyncSetChange<String>>()
        val listener: (SyncSetChange<String>) -> Unit = { change -> received.add(change) }
        val first = set.addListener(listener)
        val second = set.addListener(listener)

        set.add("a")
        first.close()
        set.add("b")
        second.close()
        set.add("c")

        val addedA = SyncSetChange.Added("a")
        val expected = listOf<SyncSetChange<String>>(addedA, addedA, SyncSetChange.Added("b"))
        assertEquals(expected, received)
    }

    @Test
    fun `a local change runs on the calling thread and a remote one does not`() = runTest {
        val setId = "thread-" + UUID.randomUUID()
        val writer = syncSet(setId, node("writer"))
        val reader = syncSet(setId, node("reader"))
        val writerChanges = writer.record()
        val readerChanges = reader.record()
        val callingThread = Thread.currentThread()

        writer.add("a")

        assertSame(callingThread, writerChanges.next().thread)
        val remoteThread = readerChanges.next().thread
        assertTrue(remoteThread.name.startsWith("redisson-"), remoteThread.name)
    }

    @Test
    fun `a Remote compare operation notifies both nodes`() = runTest {
        val mapId = "compare-" + UUID.randomUUID()
        val writer = syncMap(mapId, node("writer"))
        val reader = syncMap(mapId, node("reader"))
        val writerChanges = writer.record()
        val readerChanges = reader.record()

        writer.putRemote(key = "key", value = "one")
        val created = SyncMapChange.Put(key = "key", new = "one", old = null)
        assertBothSee(created, writerChanges, readerChanges)

        val wasReplaced = writer.replaceIfEqualsRemote(
            key = "key",
            expectedValue = "one",
            newValue = "two",
        )
        assertTrue(wasReplaced)
        val replaced = SyncMapChange.Put(key = "key", new = "two", old = "one")
        assertBothSee(replaced, writerChanges, readerChanges)

        val wasRemoved = writer.removeIfEqualsRemote(key = "key", expectedValue = "two")
        assertTrue(wasRemoved)
        val removed = SyncMapChange.Removed(key = "key", removed = "two")
        assertBothSee(removed, writerChanges, readerChanges)

        writer.putRemote(key = "other", value = "three")
        writerChanges.next()
        readerChanges.next()

        writer.clear()
        assertBothSee(SyncMapChange.Cleared, writerChanges, readerChanges)
    }

    private fun assertBothSee(
        expected: SyncMapChange<String, String>,
        writerChanges: Deliveries<SyncMapChange<String, String>>,
        readerChanges: Deliveries<SyncMapChange<String, String>>,
    ) {
        assertEquals(expected, writerChanges.next().change, "writer")
        assertEquals(expected, readerChanges.next().change, "reader")
    }
}
