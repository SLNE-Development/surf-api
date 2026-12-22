package dev.slne.surf.redis.sync

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.map.SyncMapChange
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Verifies that a stored entry which cannot be decoded stays out of the local view of a sync
 * structure instead of failing its load, and that later writes still apply without a resync.
 */
class UnreadableEntryTest {

    @Test
    fun `a SyncMap with an unreadable key and value connects with the readable entries`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("unreadable-map")
            val writer = nodes.connect("writer") {}
            writer.redisson
                .getMap<String, String>("surf-redis:sync:map:$id:snapshot", StringCodec.INSTANCE)
                .putAll(mapOf("1" to "10", "2" to UNREADABLE, UNREADABLE to "30"))
            lateinit var map: SyncMap<Int, Int>
            lateinit var other: SyncMap<Int, Int>

            nodes.connect("node-a") { map = createSyncMap(id) }
            nodes.connect("node-b") { other = createSyncMap(id) }

            assertEquals(expected = mapOf(1 to 10), actual = map.snapshot())
            assertEquals(expected = mapOf(1 to 10), actual = runBlocking { map.snapshotRemote() })
            val epoch = map.resyncEpoch()
            runBlocking { other.putAndAwait(4, 40) }
            assertTrue(awaitCondition { map.get(4) == 40 }, "the other node's put arrived")
            assertEquals(expected = epoch, actual = map.resyncEpoch())
        }
    }

    @Test
    fun `a resync leaves an entry that became unreadable out and reports it as removed`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("unreadable-resync")
            lateinit var map: SyncMap<Int, Int>
            val api = nodes.connect("node-a") { map = createSyncMap(id) }
            runBlocking {
                map.putAndAwait(1, 10)
                map.putAndAwait(2, 20)
            }
            val changes = CopyOnWriteArrayList<SyncMapChange<Int, Int>>()
            map.addListener { change -> changes += change }
            val epoch = map.resyncEpoch()

            api.commitWithoutEvent("surf-redis:sync:map:$id:version") {
                val dataKey = "surf-redis:sync:map:$id:snapshot"
                redisson.getMap<String, String>(dataKey, StringCodec.INSTANCE)["2"] = UNREADABLE
            }
            runBlocking { map.snapshotRemote() }

            assertTrue(
                awaitCondition { map.resyncEpoch() > epoch && !map.isResyncPending() },
                "the resync completed",
            )
            assertEquals(expected = mapOf(1 to 10), actual = map.snapshot())
            assertEquals(
                expected = listOf(SyncMapChange.Removed(key = 2, removed = 20)),
                actual = changes.toList(),
            )
        }
    }

    @Test
    fun `a SyncSet with an unreadable element connects with the readable ones`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("unreadable-set")
            val writer = nodes.connect("writer") {}
            writer.redisson
                .getSet<String>("surf-redis:sync:set:$id:snapshot", StringCodec.INSTANCE)
                .addAll(listOf("1", UNREADABLE))
            lateinit var set: SyncSet<Int>
            lateinit var other: SyncSet<Int>

            nodes.connect("node-a") { set = createSyncSet(id) }
            nodes.connect("node-b") { other = createSyncSet(id) }

            assertEquals(expected = setOf(1), actual = set.snapshot())
            val epoch = set.resyncEpoch()
            runBlocking { other.addAndAwait(2) }
            assertTrue(awaitCondition { set.contains(2) }, "the other node's add arrived")
            assertEquals(expected = epoch, actual = set.resyncEpoch())
        }
    }

    @Test
    fun `a SyncValue holding an unreadable value connects with its default value`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("unreadable-value")
            val writer = nodes.connect("writer") {}
            writer.redisson
                .getBucket<String>("surf-redis:sync:value:$id:snapshot", StringCodec.INSTANCE)
                .set(UNREADABLE)
            lateinit var value: SyncValue<Int>
            lateinit var other: SyncValue<Int>

            nodes.connect("node-a") { value = createSyncValue(id, 7) }
            nodes.connect("node-b") { other = createSyncValue(id, 7) }

            assertEquals(expected = 7, actual = value.get())
            assertEquals(expected = 7, actual = runBlocking { value.getRemote() })
            runBlocking { other.setAndAwait(8) }
            assertTrue(
                awaitCondition { value.get() == 8 && !value.isResyncPending() },
                "the other node's first set arrived",
            )
            val epoch = value.resyncEpoch()
            runBlocking { other.setAndAwait(9) }
            assertTrue(awaitCondition { value.get() == 9 }, "the other node's second set arrived")
            assertEquals(expected = epoch, actual = value.resyncEpoch())
        }
    }

    @Test
    fun `an unreadable element that another node adds does not keep a SyncList resyncing`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("unreadable-foreign")
            lateinit var list: SyncList<Int>
            lateinit var otherType: SyncList<String>
            lateinit var other: SyncList<Int>
            nodes.connect("node-a") { list = createSyncList(id) }
            nodes.connect("node-b") { otherType = createSyncList(id) }
            nodes.connect("node-c") { other = createSyncList(id) }
            val epoch = list.resyncEpoch()

            runBlocking { otherType.addAndAwait(UNREADABLE) }
            assertTrue(
                awaitCondition { list.resyncEpoch() > epoch && !list.isResyncPending() },
                "the resync completed",
            )
            val resyncedEpoch = list.resyncEpoch()
            runBlocking { other.addAndAwait(5) }

            assertTrue(awaitCondition { list.snapshot() == listOf(5) }, "the later add arrived")
            assertEquals(expected = resyncedEpoch, actual = list.resyncEpoch())
        }
    }

    @Test
    fun `writes around an unreadable element of a SyncList change the intended element`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("unreadable-list")
            val dataKey = "surf-redis:sync:list:$id:snapshot"
            val api = nodes.connect("writer") {}
            api.redisson
                .getList<String>(dataKey, StringCodec.INSTANCE)
                .addAll(listOf("10", UNREADABLE, "30"))
            lateinit var a: SyncList<Int>
            lateinit var b: SyncList<Int>

            nodes.connect("node-a") { a = createSyncList(id) }
            nodes.connect("node-b") { b = createSyncList(id) }

            assertEquals(expected = listOf(10, 30), actual = a.snapshot())
            val epochs = listOf(a.resyncEpoch(), b.resyncEpoch())

            runBlocking { b.addAndAwait(40) }
            api.assertConverged(dataKey, a, b, "10", UNREADABLE, "30", "40")
            runBlocking { a.setAndAwait(1, 31) }
            api.assertConverged(dataKey, a, b, "10", UNREADABLE, "31", "40")
            runBlocking { a.removeAtAndAwait(2) }
            api.assertConverged(dataKey, a, b, "10", UNREADABLE, "31")
            runBlocking { a.addRemote(50) }
            api.assertConverged(dataKey, a, b, "10", UNREADABLE, "31", "50")
            runBlocking { b.removeAtRemote(2) }
            api.assertConverged(dataKey, a, b, "10", UNREADABLE, "50")
            runBlocking { a.removeIfAndAwait { element -> element == 50 } }
            api.assertConverged(dataKey, a, b, "10", UNREADABLE)
            runBlocking { b.removeAndAwait(10) }
            api.assertConverged(dataKey, a, b, UNREADABLE)
            runBlocking { a.addAndAwait(60) }
            api.assertConverged(dataKey, a, b, UNREADABLE, "60")
            runBlocking { b.setAndAwait(0, 61) }
            api.assertConverged(dataKey, a, b, UNREADABLE, "61")
            runBlocking { a.clearAndAwait() }
            api.assertConverged(dataKey, a, b)
            runBlocking { b.addAndAwait(70) }
            api.assertConverged(dataKey, a, b, "70")

            assertEquals(expected = epochs, actual = listOf(a.resyncEpoch(), b.resyncEpoch()))
        }
    }

    @Test
    fun `a resync updates which elements a SyncList leaves out`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("unreadable-list-resync")
            val dataKey = "surf-redis:sync:list:$id:snapshot"
            lateinit var list: SyncList<Int>
            val api = nodes.connect("node-a") { list = createSyncList(id) }
            runBlocking {
                list.addAndAwait(1)
                list.addAndAwait(2)
            }
            val epoch = list.resyncEpoch()

            api.commitWithoutEvent("surf-redis:sync:list:$id:version") {
                redisson.getDeque<String>(dataKey, StringCodec.INSTANCE).addFirst(UNREADABLE)
            }
            runBlocking { list.snapshotRemote() }
            assertTrue(
                awaitCondition { list.resyncEpoch() > epoch && !list.isResyncPending() },
                "the resync completed",
            )
            runBlocking { list.setAndAwait(0, 3) }

            assertEquals(expected = listOf(UNREADABLE, "3", "2"), actual = api.rawList(dataKey))
            assertEquals(expected = listOf(3, 2), actual = list.snapshot())
        }
    }

    /**
     * Asserts that Redis holds [stored] under [dataKey] and that both nodes hold its readable
     * elements.
     */
    private fun RedisApi.assertConverged(
        dataKey: String,
        a: SyncList<Int>,
        b: SyncList<Int>,
        vararg stored: String,
    ) {
        val readable = stored.mapNotNull(String::toIntOrNull)

        assertEquals(expected = stored.toList(), actual = rawList(dataKey))
        assertTrue(
            awaitCondition { a.snapshot() == readable && b.snapshot() == readable },
            "expected $readable, but a holds ${a.snapshot()} and b holds ${b.snapshot()}",
        )
    }

    private companion object {
        const val UNREADABLE = "oops"
    }
}
