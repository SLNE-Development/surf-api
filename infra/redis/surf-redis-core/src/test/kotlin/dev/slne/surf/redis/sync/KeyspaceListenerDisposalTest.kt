package dev.slne.surf.redis.sync

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.ReproRedis
import kotlinx.serialization.builtins.serializer
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import reactor.core.Disposable
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Verifies that disposing a sync structure removes its keyspace-event listeners from the Redisson
 * client, which other structures and nodes of the process share.
 */
class KeyspaceListenerDisposalTest {

    @Test
    fun `disposing every structure type leaves only the listeners of other structures`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("keyspace")
            lateinit var structures: List<Disposable>
            val api = nodes.connect("node-a") {
                structures = listOf(
                    createSyncValue(id, 0) as Disposable,
                    createSyncList<Int>(id) as Disposable,
                    createSyncMap(id, Int.serializer(), Int.serializer()) as Disposable,
                    createSyncSet<Int>(id) as Disposable,
                )
            }
            val otherApi = nodes.connect("node-b") { createSyncSet<Int>(id) }
            assertSame(api.rawRedissonReactive, otherApi.rawRedissonReactive, "control: one client")
            val before = keyspaceListenerCounts(api)
            assertTrue(
                before.values.all { count -> count > structures.size },
                "control: every structure listens: $before",
            )

            for (structure in structures) {
                structure.dispose()
            }

            assertEquals(
                before.mapValues { (_, count) -> count - structures.size },
                keyspaceListenerCounts(api),
                "keyspace-event listeners after disposing ${structures.size} structures",
            )
        }
    }

    /**
     * Counts the listeners that the client of [api] has subscribed per keyspace-event pattern.
     */
    private fun keyspaceListenerCounts(api: RedisApi): Map<String, Int> {
        return listOf("__keyevent@*:expired", "__keyevent@*:del").associateWith { pattern ->
            api.redisson.getTopic(pattern, StringCodec.INSTANCE).countListeners()
        }
    }
}
