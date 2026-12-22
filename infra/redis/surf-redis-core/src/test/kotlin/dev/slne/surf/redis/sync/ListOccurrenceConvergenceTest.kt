package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.list.SyncList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a [SyncList] removal takes out the occurrence Redis removes, which it picks by
 * the encoded value and not by equality.
 *
 * Redis removes the first occurrence of an encoded value. An element that is equal to another one
 * but encodes differently, and a predicate that selects a later occurrence of a duplicate, would
 * otherwise leave the local list and Redis on different elements without any version gap.
 */
class ListOccurrenceConvergenceTest {

    @Test
    fun `a removeIf that selects only the second occurrence of a duplicate converges`() {
        withNodes(Int.serializer(), listOf(1, 2, 1)) { list, _, remoteList ->
            var seen = 0

            assertRemoved(list.removeIf { element -> element == 1 && ++seen == 2 })

            assertConverged(list, remoteList, Int::toString)
        }
    }

    @Test
    fun `a removeIfAndAwait that selects only the second occurrence of a duplicate converges`() {
        withNodes(Int.serializer(), listOf(1, 2, 1)) { list, _, remoteList ->
            var seen = 0

            assertRemoved(
                runBlocking { list.removeIfAndAwait { element -> element == 1 && ++seen == 2 } },
            )

            assertConverged(list, remoteList, Int::toString)
        }
    }

    @Test
    fun `a removeIfAndAwait that selects the first occurrence of a duplicate does not resync`() {
        withNodes(Int.serializer(), listOf(1, 2, 1)) { list, _, remoteList ->
            val epochBefore = list.resyncEpoch()
            var seen = 0

            assertRemoved(
                runBlocking { list.removeIfAndAwait { element -> element == 1 && ++seen == 1 } },
            )

            assertConverged(list, remoteList, Int::toString)
            assertFalse(list.isResyncPending(), "a resync was requested by the removal")
            assertEquals(epochBefore, list.resyncEpoch(), "snapshots applied after the removal")
        }
    }

    @Test
    fun `a remove of an element that encodes differently from an equal one converges`() {
        withNodes(ScoredSerializer, ELEMENTS) { list, _, remoteList ->
            assertRemoved(list.remove(LAST))

            assertConverged(list, remoteList, ::encoded)
        }
    }

    @Test
    fun `a removeAndAwait of an element that encodes differently from an equal one converges`() {
        withNodes(ScoredSerializer, ELEMENTS) { list, _, remoteList ->
            assertRemoved(runBlocking { list.removeAndAwait(LAST) })

            assertConverged(list, remoteList, ::encoded)
        }
    }

    @Test
    fun `a node that applies the remove of an element with an equal one before it converges`() {
        withNodes(ScoredSerializer, ELEMENTS) { list, otherList, remoteList ->
            assertTrue(
                awaitCondition(CONVERGENCE_TIMEOUT) { otherList.size() == ELEMENTS.size },
                "control: the other node holds the elements",
            )

            assertRemoved(runBlocking { list.removeAndAwait(LAST) })

            assertConverged(otherList, remoteList, ::encoded)
        }
    }

    private fun assertRemoved(hasRemoved: Boolean) {
        assertTrue(hasRemoved, "control: an element was removed")
    }

    private fun <E : Any> assertConverged(
        list: SyncList<E>,
        remoteList: () -> List<String>,
        encode: (E) -> String,
    ) {
        val converged = awaitCondition(CONVERGENCE_TIMEOUT) {
            list.snapshot().map(encode) == remoteList().map { raw -> raw.trim('"') }
        }

        assertTrue(
            converged,
            "local list is ${list.snapshot().map(encode)} but Redis holds ${remoteList()} " +
                "$CONVERGENCE_TIMEOUT after the removal",
        )
    }

    /**
     * Runs [test] with two nodes of one [SyncList] holding [elements]: the list of the first node,
     * the list of the second node and a reader of the raw Redis list.
     */
    private fun <E : Any> withNodes(
        serializer: KSerializer<E>,
        elements: List<E>,
        test: (list: SyncList<E>, otherList: SyncList<E>, remoteList: () -> List<String>) -> Unit,
    ) {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("list-occurrence")
            lateinit var list: SyncList<E>
            lateinit var otherList: SyncList<E>
            val api = nodes.connect("node-a") { list = createSyncList(id, serializer) }
            nodes.connect("node-b") { otherList = createSyncList(id, serializer) }
            val dataKey = "surf-redis:sync:list:$id:snapshot"

            runBlocking {
                for (element in elements) {
                    list.addAndAwait(element)
                }
            }

            test(list, otherList) { api.rawList(dataKey) }
        }
    }

    private fun encoded(value: Scored): String = "${value.id}:${value.score}"

    private companion object {
        val FIRST = Scored(id = 1, score = 10)
        val MIDDLE = Scored(id = 2, score = 0)
        val LAST = Scored(id = 1, score = 20)
        val ELEMENTS = listOf(FIRST, MIDDLE, LAST)
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
