package dev.slne.surf.redis.repro

import dev.slne.surf.redis.sync.set.SyncSet
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

/**
 * FR-0023: verifies that two sync structures with the same id in one process, on two RedisApis or
 * on one, apply each other's stream events.
 */
class FR0023ReproTest {

    @Test
    fun `a second RedisApi of the process sees writes to a shared structure id`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("fr23-set")
            lateinit var writer: SyncSet<String>
            lateinit var reader: SyncSet<String>

            nodes.connect("plugin-a") { writer = createSyncSet(id) }
            nodes.connect("plugin-b") { reader = createSyncSet(id) }

            runBlocking { writer.addAndAwait("x") }

            assertTrue(
                awaitCondition { runBlocking { reader.containsRemote("x") } },
                "control: Redis holds the element written by the other RedisApi",
            )
            assertTrue(
                awaitCondition { reader.contains("x") },
                "the reader's local view never received the element that Redis holds " +
                    "(reader.contains = ${reader.contains("x")}, " +
                    "reader.containsRemote = ${runBlocking { reader.containsRemote("x") }})",
            )
        }
    }

    @Test
    fun `a second structure with the same id on one RedisApi sees writes to the first`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("fr23-twice")
            lateinit var first: SyncSet<String>
            lateinit var second: SyncSet<String>

            nodes.connect("plugin-a") {
                first = createSyncSet(id)
                second = createSyncSet(id)
            }

            runBlocking { first.addAndAwait("x") }

            assertTrue(
                awaitCondition { runBlocking { second.containsRemote("x") } },
                "control: Redis holds the element written through the first structure",
            )
            assertTrue(
                awaitCondition { second.contains("x") },
                "the second structure's local view never received the element that Redis holds",
            )
        }
    }
}
