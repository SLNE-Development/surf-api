package dev.slne.surf.redis.repro

import dev.slne.surf.redis.sync.list.SyncList
import dev.slne.surf.redis.sync.list.SyncListChange
import dev.slne.surf.redis.sync.set.SyncSet
import dev.slne.surf.redis.sync.set.SyncSetChange
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertTrue

/**
 * FR-0027: verifies that a listener hears about the elements that a resync adds to the local
 * collection.
 *
 * A `snapshotRemote` that reads a state ahead of the local view requests such a resync. Each round
 * repeats the scenario with a fresh element, because a poll that delivers the other node's event
 * before `snapshotRemote` leaves no difference for a resync in that round.
 */
class FR0027ReproTest {

    @Test
    fun `snapshotRemote of a SyncList notifies listeners of the elements it absorbs`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("fr27-list")
            lateinit var writer: SyncList<String>
            lateinit var observer: SyncList<String>

            nodes.connect("node-b") { writer = createSyncList(id) }
            nodes.connect("node-a") { observer = createSyncList(id) }

            val changes = CopyOnWriteArrayList<SyncListChange<String>>()
            observer.addListener { change -> changes += change }

            for (round in 1..ROUNDS) {
                val element = "element-$round"

                runBlocking { writer.addAndAwait(element) }
                runBlocking { observer.snapshotRemote() }

                assertTrue(
                    awaitCondition { observer.contains(element) },
                    "round $round, control: the resync put $element into the local list",
                )

                val sawElement = awaitCondition {
                    changes.any { change ->
                        change is SyncListChange.Added<*> && change.element == element
                    }
                }

                assertTrue(
                    sawElement,
                    "round $round: the local list holds $element but its listener only received " +
                        "$changes",
                )
            }
        }
    }

    @Test
    fun `snapshotRemote of a SyncSet notifies listeners of the elements it absorbs`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("fr27-set")
            lateinit var writer: SyncSet<String>
            lateinit var observer: SyncSet<String>

            nodes.connect("node-b") { writer = createSyncSet(id) }
            nodes.connect("node-a") { observer = createSyncSet(id) }

            val changes = CopyOnWriteArrayList<SyncSetChange<String>>()
            observer.addListener { change -> changes += change }

            for (round in 1..ROUNDS) {
                val element = "element-$round"

                runBlocking { writer.addAndAwait(element) }
                runBlocking { observer.snapshotRemote() }

                assertTrue(
                    awaitCondition { observer.contains(element) },
                    "round $round, control: the resync put $element into the local set",
                )

                val sawElement = awaitCondition {
                    changes.any { change ->
                        change is SyncSetChange.Added<*> && change.element == element
                    }
                }

                assertTrue(
                    sawElement,
                    "round $round: the local set holds $element but its listener only received " +
                        "$changes",
                )
            }
        }
    }

    private companion object {
        const val ROUNDS = 3
    }
}
