package dev.slne.surf.redis.repro

import dev.slne.surf.redis.sync.map.SyncMap
import dev.slne.surf.redis.sync.map.SyncMapChange
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertTrue

/**
 * FR-0025: verifies that the listeners of a node hear about the change of another node that a
 * resync absorbs, after an own write whose version jumps past that change requested the resync.
 *
 * Each round repeats the scenario with a fresh key, because a poll that happens to deliver the
 * other node's event before the own write would hide the defect for that round.
 */
class FR0025ReproTest {

    @Test
    fun `a resync that absorbs a change of another node notifies the listeners`() {
        ReproRedis.Nodes().use { nodes ->
            val id = ReproRedis.uniqueId("fr25-map")
            lateinit var writer: SyncMap<Int, Int>
            lateinit var observer: SyncMap<Int, Int>

            nodes.connect("node-b") { writer = createSyncMap(id) }
            nodes.connect("node-a") { observer = createSyncMap(id) }

            val changes = CopyOnWriteArrayList<SyncMapChange<Int, Int>>()
            observer.addListener { change -> changes += change }

            for (round in 1..ROUNDS) {
                val foreignKey = round * 10
                val ownKey = round * 10 + 1

                runBlocking { writer.putAndAwait(foreignKey, foreignKey) }
                runBlocking { observer.putAndAwait(ownKey, ownKey) }

                assertTrue(
                    awaitCondition { observer[foreignKey] == foreignKey },
                    "round $round, control: the local view of A holds B's entry",
                )

                val sawForeignPut = awaitCondition {
                    changes.any { change ->
                        change is SyncMapChange.Put<*, *> && change.key == foreignKey
                    }
                }

                assertTrue(
                    sawForeignPut,
                    "round $round: A's local view holds B's entry $foreignKey but its listener " +
                        "only received $changes",
                )
            }
        }
    }

    private companion object {
        const val ROUNDS = 3
    }
}
