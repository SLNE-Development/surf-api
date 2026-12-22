package dev.slne.surf.redis.sync

import dev.slne.surf.redis.RedisApi
import dev.slne.surf.redis.repro.*
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.value.SyncValue
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.redisson.client.codec.StringCodec
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * Verifies that a snapshot replaces the local view of a node only while neither an own write nor
 * the application of another snapshot overlaps its read.
 *
 * A commit of another node that appends no stream event leaves Redis ahead of the tracker of the
 * node, so that only a snapshot can bring it to the local view.
 */
class SnapshotConvergenceTest {

    @Test
    fun `an add in flight while snapshotRemote reads an older snapshot stays in the local view`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("snapshot-set")
                lateinit var set: SyncSet<Int>
                nodes.connect("node-a", proxy.redisUri) { set = createSyncSet(id) }
                val observer = nodes.connect("observer") {}
                runBlocking { set.addAndAwait(WARM_UP_VALUE) }
                observer.commitWithoutEvent("surf-redis:sync:set:$id:version") {
                    val dataKey = "surf-redis:sync:set:$id:snapshot"
                    val data = redisson.getSet<String>(dataKey, StringCodec.INSTANCE)
                    data.add(REMOTE_VALUE.toString())
                }

                val snapshotReply = proxy.holdReplyContaining(REMOTE_VALUE.toString())
                val remoteSnapshot = AtomicReference<Set<Int>>()
                val reader = thread(name = "remote-read") {
                    remoteSnapshot.set(runBlocking { set.snapshotRemote() })
                }
                assertReached(snapshotReply, "control: Redis answered the snapshot of node a")

                val addReply = proxy.holdReplyTo("EVALSHA")
                set.add(LOCAL_VALUE)
                assertReached(addReply, "control: node a sends its add")

                snapshotReply.release()
                reader.join()

                assertEquals(
                    expected = setOf(WARM_UP_VALUE, REMOTE_VALUE),
                    actual = remoteSnapshot.get(),
                    message = "control: the snapshot is older than the add",
                )
                assertTrue(
                    LOCAL_VALUE in set,
                    "node a holds ${set.snapshot()} while its add of $LOCAL_VALUE is in flight",
                )

                addReply.release()

                val expected = setOf(WARM_UP_VALUE, LOCAL_VALUE, REMOTE_VALUE)
                assertTrue(
                    awaitCondition(CONVERGENCE_TIMEOUT) { set.snapshot() == expected },
                    "node a holds ${set.snapshot()} but Redis holds $expected",
                )
            }
        }
    }

    @Test
    fun `getRemote returns the committed value and leaves the local view to a resync`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("snapshot-value")
                lateinit var value: SyncValue<Int>
                nodes.connect("node-a", proxy.redisUri) { value = createSyncValue(id, 0) }
                val observer = nodes.connect("observer") {}
                runBlocking { value.setAndAwait(WARM_UP_VALUE) }
                observer.commitValueWithoutEvent(id, REMOTE_VALUE)

                val remoteReadReply = proxy.holdReplyTo("EVALSHA")
                val remoteValue = AtomicReference<Int>()
                val reader = thread(name = "remote-read") {
                    remoteValue.set(runBlocking { value.getRemote() })
                }
                assertReached(remoteReadReply, "control: node a sends its remote read")
                val resyncReply = proxy.holdReplyTo("EVALSHA")
                remoteReadReply.release()
                reader.join()

                assertEquals(REMOTE_VALUE, remoteValue.get())
                assertEquals(
                    expected = WARM_UP_VALUE,
                    actual = value.get(),
                    message = "getRemote replaced the local view",
                )
                assertReached(resyncReply, "node a did not request a resync")

                resyncReply.release()

                assertTrue(
                    awaitCondition(CONVERGENCE_TIMEOUT) { value.get() == REMOTE_VALUE },
                    "node a holds ${value.get()} but Redis holds $REMOTE_VALUE",
                )
            }
        }
    }

    @Test
    fun `a set while the initial snapshot is on its way converges`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("snapshot-init")
                val observer = nodes.connect("observer") {}
                observer.commitValueWithoutEvent(id, REMOTE_VALUE)

                val initReply = proxy.holdReplyContaining(REMOTE_VALUE.toString())
                lateinit var nodeApi: RedisApi
                lateinit var value: SyncValue<Int>
                val connection = thread(name = "connect") {
                    nodes.connect("node-a", proxy.redisUri) {
                        nodeApi = this
                        value = createSyncValue(id, 0)
                    }
                }
                assertReached(initReply, "control: Redis answered the initial snapshot")
                nodeApi.occupyHeldConnection("$id:blocking")

                value.set(LOCAL_VALUE)
                assertTrue(
                    awaitCondition { value.resyncEpoch() > 0L && !value.isResyncPending() },
                    "control: the set resynced node a before its initial snapshot arrived",
                )

                initReply.release()
                connection.join()

                val dataKey = "surf-redis:sync:value:$id:snapshot"
                assertEquals(
                    expected = LOCAL_VALUE.toString(),
                    actual = observer.rawGet(dataKey),
                    message = "control: Redis committed the set",
                )
                assertTrue(
                    awaitCondition(CONVERGENCE_TIMEOUT) { value.get() == LOCAL_VALUE },
                    "node a holds ${value.get()} but Redis holds ${observer.rawGet(dataKey)}",
                )
            }
        }
    }

    @Test
    fun `a deletion while the initial snapshot is on its way converges`() {
        withDeletionEvents {
            ReproRedis.ReplyHoldingProxy().use { proxy ->
                ReproRedis.Nodes().use { nodes ->
                    val id = ReproRedis.uniqueId("snapshot-deletion")
                    val observer = nodes.connect("observer") {}
                    observer.commitValueWithoutEvent(id, REMOTE_VALUE)

                    val initReply = proxy.holdReplyContaining(REMOTE_VALUE.toString())
                    lateinit var nodeApi: RedisApi
                    lateinit var value: SyncValue<Int>
                    val connection = thread(name = "connect") {
                        nodes.connect("node-a", proxy.redisUri) {
                            nodeApi = this
                            value = createSyncValue(id, 0)
                        }
                    }
                    assertReached(initReply, "control: Redis answered the initial snapshot")
                    nodeApi.occupyHeldConnection("$id:blocking")

                    val dataKey = "surf-redis:sync:value:$id:snapshot"
                    observer.redisson.getBucket<String>(dataKey, StringCodec.INSTANCE).delete()
                    assertTrue(
                        awaitCondition { value.resyncEpoch() > 0L && !value.isResyncPending() },
                        "control: the deletion resynced node a before its initial snapshot arrived",
                    )

                    initReply.release()
                    connection.join()

                    assertEquals(
                        expected = 0,
                        actual = value.get(),
                        message = "node a holds the value of a deleted key",
                    )
                }
            }
        }
    }

    /**
     * Runs [block] while Redis publishes a keyspace event for every generic command, such as a
     * deletion.
     */
    private fun withDeletionEvents(block: () -> Unit) {
        configureKeyspaceEvents("Eg")

        try {
            block()
        } finally {
            configureKeyspaceEvents("")
        }
    }

    private fun configureKeyspaceEvents(flags: String) {
        val result = ReproRedis.container
            .execInContainer("redis-cli", "config", "set", "notify-keyspace-events", flags)

        check(result.exitCode == 0) { "Redis rejected the keyspace event flags '$flags'." }
    }

    /**
     * Runs [write], which changes the data of a sync structure, and advances the version under
     * [versionKey] without appending a stream event.
     */
    private fun RedisApi.commitWithoutEvent(versionKey: String, write: RedisApi.() -> Unit) {
        write()
        redisson.getAtomicLong(versionKey).incrementAndGet()
    }

    private fun RedisApi.commitValueWithoutEvent(id: String, value: Int) {
        commitWithoutEvent("surf-redis:sync:value:$id:version") {
            redisson.getBucket<String>("surf-redis:sync:value:$id:snapshot", StringCodec.INSTANCE)
                .set(value.toString())
        }
    }

    /**
     * Sends a blocking read of the empty list [key], which keeps its connection out of the pool.
     *
     * Redisson sends the next command over the connection it used last, where its reply would queue
     * behind a held one. With that connection taken, the next command uses another one.
     */
    private fun RedisApi.occupyHeldConnection(key: String) {
        redisson.getBlockingQueue<String>(key, StringCodec.INSTANCE).pollAsync(3, TimeUnit.SECONDS)
    }

    private companion object {
        const val WARM_UP_VALUE = 1
        const val LOCAL_VALUE = 5

        /**
         * Distinct enough that only a snapshot reply contains its encoding.
         */
        const val REMOTE_VALUE = 987654321
        val CONVERGENCE_TIMEOUT = 5.seconds
    }
}
