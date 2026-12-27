package dev.slne.surf.api.npc.impl.body

import dev.slne.surf.api.npc.impl.NpcPlatform
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.kyori.adventure.key.Key
import org.springframework.stereotype.Component

/**
 * The bodies of all NPCs of one server, which it keeps in line with the states of the NPCs.
 *
 * A server has one instance, shared by the NPCs of all plugins. The platform reports to it the
 * chunks that load.
 *
 * Thread-safe.
 */
@InternalSurfApi
@Component
class NpcBodies(internal val platform: NpcPlatform) {

    private val chunkIndex = NpcChunkIndex()
    private val repair = NpcRepair(platform)

    /**
     * Requests a flush for the NPCs in the chunk. To be called on every load of a chunk, once
     * [NpcPlatform.isChunkLoaded] is true for it.
     */
    fun chunkLoaded(worldKey: Key, chunkX: Int, chunkZ: Int) {
        for (flush in chunkIndex.flushesIn(NpcChunk(worldKey, chunkX, chunkZ))) {
            flush.request()
        }
    }

    internal fun add(flush: NpcFlush) {
        repair.add(flush)
        changed(flush)
    }

    /**
     * Files the NPC before it requests the flush, which checks the chunk, so that no load of that
     * chunk is missed.
     */
    internal fun changed(flush: NpcFlush) {
        chunkIndex.file(flush)
        flush.request()
    }

    internal fun forget(flush: NpcFlush) {
        repair.remove(flush)
    }
}
