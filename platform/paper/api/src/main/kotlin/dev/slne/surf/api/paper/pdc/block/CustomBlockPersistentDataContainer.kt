package dev.slne.surf.api.paper.pdc.block

import org.bukkit.Chunk
import org.bukkit.block.Block
import org.bukkit.persistence.PersistentDataContainer
import org.jetbrains.annotations.ApiStatus

/**
 * Persistent data of one block, stored in the persistent data container of the block's chunk.
 *
 * A container is a live view: every read and write goes to the chunk's current data, so all
 * containers of one block share their state and a container stays usable for as long as it is
 * held. Each call resolves the chunk and loads it if it is not loaded, so use a container only on
 * the thread that owns the block.
 */
@ApiStatus.NonExtendable
interface CustomBlockPersistentDataContainer : PersistentDataContainer {

    /**
     * The chunk that holds the block, resolved on each access.
     */
    val chunk: Chunk

    /**
     * Copies this block's data to [block], overwriting the keys both blocks hold; other keys of
     * [block] stay.
     */
    fun copyTo(block: Block)

    /**
     * Removes all data of this block.
     */
    fun clear()
}
