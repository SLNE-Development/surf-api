package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.npc.NpcLocation
import net.kyori.adventure.key.Key
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor

/**
 * A chunk of a world, by its chunk coordinates.
 */
internal data class NpcChunk(val worldKey: Key, val x: Int, val z: Int)

internal val NpcLocation.chunk: NpcChunk
    get() = NpcChunk(worldKey, floor(x).toInt() shr 4, floor(z).toInt() shr 4)

/**
 * The NPCs that are not deleted, by the chunk they stand in.
 *
 * Thread-safe. A [file] call reads the location within the atomic step that files the NPC, so
 * that of concurrent calls the last one files the last location.
 */
internal class NpcChunkIndex {

    private val flushesByChunk = ConcurrentHashMap<NpcChunk, MutableSet<NpcFlush>>()
    private val chunkByFlush = ConcurrentHashMap<NpcFlush, NpcChunk>()

    /**
     * Files the NPC of [flush] under the chunk it stands in, or drops it once it is deleted.
     */
    fun file(flush: NpcFlush) {
        chunkByFlush.compute(flush) { _, previous ->
            val state = flush.npc.state
            val chunk = if (state.isDeleted) null else state.location.chunk

            if (chunk != previous) {
                if (previous != null) {
                    leave(previous, flush)
                }
                if (chunk != null) {
                    enter(chunk, flush)
                }
            }

            chunk
        }
    }

    fun flushesIn(chunk: NpcChunk): Set<NpcFlush> = flushesByChunk[chunk].orEmpty()

    private fun enter(chunk: NpcChunk, flush: NpcFlush) {
        flushesByChunk.compute(chunk) { _, flushes ->
            val entered = flushes ?: ConcurrentHashMap.newKeySet()
            entered.add(flush)

            entered
        }
    }

    private fun leave(chunk: NpcChunk, flush: NpcFlush) {
        flushesByChunk.computeIfPresent(chunk) { _, flushes ->
            flushes.remove(flush)

            flushes.takeUnless { it.isEmpty() }
        }
    }
}
