package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.npc.impl.body.NpcBodies
import dev.slne.surf.api.paper.event.BukkitListener
import org.bukkit.entity.Entity
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.world.EntitiesLoadEvent
import org.bukkit.event.world.EntitiesUnloadEvent
import org.bukkit.event.world.WorldUnloadEvent

/**
 * Brings the NPCs of a chunk back when it loads, and removes their bodies when the chunk or its
 * world unloads.
 */
@BukkitListener
internal class PaperNpcChunkListener(
    private val platform: PaperNpcPlatform,
    private val bodies: NpcBodies,
) : Listener {

    @EventHandler
    fun onEntitiesLoad(event: EntitiesLoadEvent) {
        bodies.chunkLoaded(event.world.key(), event.chunk.x, event.chunk.z)
    }

    /**
     * Removes the bodies in the event itself: a chunk that loads again within a few ticks would
     * otherwise get the same entities back, also the ones that are not saved.
     */
    @EventHandler
    fun onEntitiesUnload(event: EntitiesUnloadEvent) {
        removeBodies(event.entities)
    }

    /**
     * A world unloads without an [EntitiesUnloadEvent] and keeps its entities, so a body in it
     * would stay intact and never come back with the world.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onWorldUnload(event: WorldUnloadEvent) {
        removeBodies(event.world.entities)
    }

    private fun removeBodies(entities: List<Entity>) {
        for (entity in entities) {
            if (platform.bodyEntities.remove(entity.uniqueId) != null) {
                entity.remove()
            }
        }
    }
}
