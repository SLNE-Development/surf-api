package dev.slne.surf.redis.sync

import dev.slne.surf.redis.codec.RedisCodec
import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.list.SyncListChange
import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.map.SyncMapChange
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.set.SyncSetChange
import dev.slne.surf.redis.sync.value.SyncValue
import dev.slne.surf.redis.sync.value.SyncValueChange
import io.netty.buffer.ByteBuf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Verifies that a resync notifies the listeners of the difference between the view it replaces and
 * the snapshot, and that the first load of a structure notifies nobody.
 *
 * The tests commit their changes directly in Redis, without a stream event, so that only a resync
 * can bring them to the local view.
 */
class ResyncChangeEventsTest {

    @Test
    fun `a resync of a SyncMap reports the removed, replaced and added entries`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("resync-map")
            lateinit var map: SyncMap<Int, Int>
            val api = nodes.connect("node-a") { map = createSyncMap(id) }
            runBlocking {
                map.putAndAwait(1, 10)
                map.putAndAwait(2, 20)
                map.putAndAwait(3, 30)
            }
            val changes = CopyOnWriteArrayList<SyncMapChange<Int, Int>>()
            map.addListener { change -> changes += change }

            api.commitWithoutEvent("surf-redis:sync:map:$id:version") {
                val dataKey = "surf-redis:sync:map:$id:snapshot"
                val data = redisson.getMap<String, String>(dataKey, StringCodec.INSTANCE)
                data.remove("1")
                data["2"] = "21"
                data["4"] = "40"
            }
            map.awaitResync { map.snapshotRemote() }

            assertEquals(
                expected = setOf(
                    SyncMapChange.Removed(key = 1, removed = 10),
                    SyncMapChange.Put(key = 2, new = 21, old = 20),
                    SyncMapChange.Put(key = 4, new = 40, old = null),
                ),
                actual = changes.toSet(),
            )
            assertEquals(expected = 3, actual = changes.size)
        }
    }

    @Test
    fun `a resync of a SyncList reports changes that lead to the snapshot in their order`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("resync-list")
            lateinit var list: SyncList<Int>
            val api = nodes.connect("node-a") { list = createSyncList(id) }
            runBlocking {
                list.addAndAwait(1)
                list.addAndAwait(2)
                list.addAndAwait(3)
            }
            val changes = CopyOnWriteArrayList<SyncListChange<Int>>()
            list.addListener { change -> changes += change }

            api.commitWithoutEvent("surf-redis:sync:list:$id:version") {
                val dataKey = "surf-redis:sync:list:$id:snapshot"
                val data = redisson.getList<String>(dataKey, StringCodec.INSTANCE)
                data.removeAt(0)
                data.add("4")
            }
            list.awaitResync { list.snapshotRemote() }

            assertEquals(
                expected = listOf(
                    SyncListChange.RemovedAt(index = 0, removed = 1),
                    SyncListChange.Added(index = 2, element = 4),
                ),
                actual = changes.toList(),
            )
        }
    }

    @Test
    fun `a resync of a SyncSet reports the removed and added elements`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("resync-set")
            lateinit var set: SyncSet<Int>
            val api = nodes.connect("node-a") { set = createSyncSet(id) }
            runBlocking {
                set.addAndAwait(1)
                set.addAndAwait(2)
            }
            val changes = CopyOnWriteArrayList<SyncSetChange<Int>>()
            set.addListener { change -> changes += change }

            api.commitWithoutEvent("surf-redis:sync:set:$id:version") {
                val dataKey = "surf-redis:sync:set:$id:snapshot"
                val data = redisson.getSet<String>(dataKey, StringCodec.INSTANCE)
                data.remove("1")
                data.add("3")
            }
            set.awaitResync { set.snapshotRemote() }

            assertEquals(
                expected = listOf(SyncSetChange.Removed(1), SyncSetChange.Added(3)),
                actual = changes.toList(),
            )
        }
    }

    @Test
    fun `a resync of a SyncValue reports the replaced value only when it differs`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("resync-value")
            lateinit var value: SyncValue<Int>
            val api = nodes.connect("node-a") { value = createSyncValue(id, 0) }
            runBlocking { value.setAndAwait(1) }
            val changes = CopyOnWriteArrayList<SyncValueChange<Int>>()
            value.addListener { change -> changes += change }
            val versionKey = "surf-redis:sync:value:$id:version"
            val dataKey = "surf-redis:sync:value:$id:snapshot"

            api.commitWithoutEvent(versionKey) {
                redisson.getBucket<String>(dataKey, StringCodec.INSTANCE).set("2")
            }
            value.awaitResync { value.getRemote() }
            api.commitWithoutEvent(versionKey) {}
            value.awaitResync { value.getRemote() }

            assertEquals(
                expected = listOf(SyncValueChange.Updated(new = 2, old = 1)),
                actual = changes.toList(),
            )
        }
    }

    @Test
    fun `a resync notifies its listeners outside the structure lock`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("resync-lock")
            lateinit var set: SyncSet<Int>
            val api = nodes.connect("node-a") { set = createSyncSet(id) }
            val wasReadable = CopyOnWriteArrayList<Boolean>()
            set.addListener {
                val reader = thread(name = "read-during-notification") { set.size() }
                reader.join(LOCK_TIMEOUT_MILLIS)
                wasReadable += !reader.isAlive
            }

            api.commitWithoutEvent("surf-redis:sync:set:$id:version") {
                val dataKey = "surf-redis:sync:set:$id:snapshot"
                redisson.getSet<String>(dataKey, StringCodec.INSTANCE).add("1")
            }
            set.awaitResync { set.snapshotRemote() }

            assertEquals(expected = listOf(true), actual = wasReadable.toList())
        }
    }

    @Test
    fun `a resync whose changes cannot be encoded applies its snapshot once`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("resync-encode-failure")
            val codec = BreakableIntCodec()
            lateinit var value: SyncValue<Int>
            val api = nodes.connect("node-a") {
                value = createSyncValue(id, codec, defaultValue = 0)
            }
            codec.isEncodingBroken = true
            val epoch = value.resyncEpoch()

            api.commitWithoutEvent("surf-redis:sync:value:$id:version") {}
            value.awaitResync { value.getRemote() }

            assertEquals(expected = epoch + 1, actual = value.resyncEpoch())
        }
    }

    @Test
    fun `the first load of a structure notifies nobody`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("first-load")
            val writer = nodes.connect("writer") {}
            writer.commitWithoutEvent("surf-redis:sync:set:$id:version") {
                val dataKey = "surf-redis:sync:set:$id:snapshot"
                redisson.getSet<String>(dataKey, StringCodec.INSTANCE).add("1")
            }
            val changes = CopyOnWriteArrayList<SyncSetChange<Int>>()
            lateinit var set: SyncSet<Int>

            nodes.connect("node-a") {
                set = createSyncSet(id)
                set.addListener { change -> changes += change }
            }

            assertEquals(
                expected = setOf(1),
                actual = set.snapshot(),
                message = "control: the first load filled the view",
            )
            assertEquals(expected = emptyList(), actual = changes.toList())
        }
    }

    /**
     * Runs [request], which asks the structure for a resync, and waits until that resync has
     * applied its snapshot and notified the listeners.
     */
    private fun Any.awaitResync(request: suspend () -> Unit) {
        val epoch = resyncEpoch()

        runBlocking { request() }

        assertTrue(
            awaitCondition { resyncEpoch() > epoch && !isResyncPending() },
            "control: the structure resynced",
        )
    }

    /**
     * An `Int` codec whose [encode] fails while [isEncodingBroken] is set.
     */
    private class BreakableIntCodec : RedisCodec<Int> {
        @Volatile
        var isEncodingBroken = false

        override fun encode(buffer: ByteBuf, value: Int) {
            check(!isEncodingBroken) { "The codec cannot encode $value." }
            buffer.writeInt(value)
        }

        override fun decode(buffer: ByteBuf): Int = buffer.readInt()
    }

    private companion object {
        const val LOCK_TIMEOUT_MILLIS = 2_000L
    }
}
