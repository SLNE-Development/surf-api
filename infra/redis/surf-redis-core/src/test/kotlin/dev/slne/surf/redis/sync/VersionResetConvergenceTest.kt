package dev.slne.surf.redis.sync

import dev.slne.surf.redis.repro.ReproRedis
import dev.slne.surf.redis.repro.awaitCondition
import dev.slne.surf.redis.sync.set.SyncSet
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Verifies that a connected node converges to the writes made after Redis lost the keys of a
 * structure, as after an expiry, and counts its versions from the start again.
 */
class VersionResetConvergenceTest {

    /**
     * One node connects before the first writes and reads their events with its poll, the other
     * one connects after them and starts at the end of the stream.
     */
    @Test
    fun `a write after the version counter restarted reaches the connected nodes`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("version-reset")
            lateinit var earlyNode: SyncSet<Int>
            lateinit var writer: SyncSet<Int>
            lateinit var lateNode: SyncSet<Int>
            lateinit var freshWriter: SyncSet<Int>
            nodes.connect("early-node") { earlyNode = createSyncSet(id) }
            val writerApi = nodes.connect("writer") { writer = createSyncSet(id) }
            runBlocking {
                writer.addAndAwait(FIRST_VALUE)
                writer.addAndAwait(SECOND_VALUE)
            }
            assertTrue(
                awaitCondition { earlyNode.snapshot() == setOf(FIRST_VALUE, SECOND_VALUE) },
                "control: the early node sees both adds",
            )
            nodes.connect("late-node") { lateNode = createSyncSet(id) }
            assertEquals(setOf(FIRST_VALUE, SECOND_VALUE), lateNode.snapshot())

            val namespace = "surf-redis:sync:set:$id:"
            writerApi.redisson.keys.delete(
                "${namespace}snapshot",
                "${namespace}version",
                "${namespace}stream",
            )
            nodes.connect("fresh-writer") { freshWriter = createSyncSet(id) }
            runBlocking { freshWriter.addAndAwait(FRESH_VALUE) }

            for (node in listOf(earlyNode, lateNode)) {
                assertTrue(
                    awaitCondition { node.snapshot() == setOf(FRESH_VALUE) },
                    "a node holds ${node.snapshot()} but Redis holds [$FRESH_VALUE]",
                )
            }
        }
    }

    /**
     * The poll of the node does not read its own write before Redis loses the keys, so the node
     * holds a version without having seen an entry of the stream.
     */
    @Test
    fun `a node that only read its own write converges after the version counter restarted`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("own-version-reset")
            lateinit var node: SyncSet<Int>
            lateinit var freshWriter: SyncSet<Int>
            val api = nodes.connect("node") { node = createSyncSet(id) }
            runBlocking { node.addAndAwait(FIRST_VALUE) }

            val namespace = "surf-redis:sync:set:$id:"
            api.redisson.keys.delete(
                "${namespace}snapshot",
                "${namespace}version",
                "${namespace}stream",
            )
            nodes.connect("fresh-writer") { freshWriter = createSyncSet(id) }
            runBlocking { freshWriter.addAndAwait(FRESH_VALUE) }

            assertTrue(
                awaitCondition { node.snapshot() == setOf(FRESH_VALUE) },
                "the node holds ${node.snapshot()} but Redis holds [$FRESH_VALUE]",
            )
        }
    }

    private companion object {
        const val FIRST_VALUE = 1
        const val SECOND_VALUE = 2
        const val FRESH_VALUE = 3
    }
}
