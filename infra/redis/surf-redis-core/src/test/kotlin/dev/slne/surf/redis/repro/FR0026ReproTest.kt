package dev.slne.surf.redis.repro

import dev.slne.surf.redis.sync.list.SyncList
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * FR-0026: verifies that an own write issued while a resync is in flight stays in the local view,
 * although Redis reads the snapshot of that resync before it commits the write.
 *
 * The resync is triggered by an event with a version gap that this test appends to the stream. In
 * the same socket write, `CLIENT PAUSE ... WRITE` stalls the snapshot script on the server. The
 * node reaches Redis through a proxy, and the test issues the own write once the proxy has
 * forwarded the snapshot script, so the append script queues up behind it and runs after the
 * snapshot was read. The pause stalls writes of every client of the shared container, so this test
 * must not run in parallel with other tests against it.
 */
class FR0026ReproTest {

    @Test
    fun `an own add issued while a resync is in flight stays in the local list`() {
        ReproRedis.ReplyHoldingProxy().use { proxy ->
            ReproRedis.Nodes().use { nodes ->
                val id = ReproRedis.uniqueId("fr26-list")
                lateinit var list: SyncList<String>
                val api = nodes.connect("node-a", proxy.redisUri) {
                    list = createSyncList(id)
                }
                val dataKey = "surf-redis:sync:list:$id:snapshot"
                val streamKey = "surf-redis:sync:list:$id:stream"

                runBlocking { list.addAndAwait("warm-up") }

                val snapshotScript = proxy.holdReplyTo("EVALSHA")
                ReproRedis.appendEventThenPauseWrites(streamKey, GAP_VERSION, PAUSE_MILLIS)
                assertTrue(
                    snapshotScript.reached.await(RESYNC_START_MILLIS, TimeUnit.MILLISECONDS),
                    "control: the resync sends its snapshot script while writes are paused",
                )
                snapshotScript.release()
                list.add("during-resync")

                assertTrue(
                    awaitCondition(PAUSE_MILLIS.milliseconds + 5.seconds) {
                        api.rawList(dataKey).any { element -> element.contains("during-resync") }
                    },
                    "control: Redis committed the element added during the resync",
                )
                val kept = awaitCondition(5.seconds) { list.contains("during-resync") }

                assertTrue(
                    kept,
                    "Redis holds ${api.rawList(dataKey)} but the local list is ${list.snapshot()}",
                )
            }
        }
    }

    private companion object {
        const val GAP_VERSION = 999L
        const val PAUSE_MILLIS = 3000L
        const val RESYNC_START_MILLIS = 2000L
    }
}
