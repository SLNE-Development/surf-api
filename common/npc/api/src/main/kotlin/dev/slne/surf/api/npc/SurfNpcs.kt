package dev.slne.surf.api.npc

import dev.slne.surf.api.spring.SurfApiBean
import org.jetbrains.annotations.ApiStatus
import java.util.*

/**
 * The NPCs of one plugin. Names are unique within it; two plugins may use the same name.
 *
 * A plugin bean injects it, and the NPCs it creates belong to that plugin. NPCs may be created from
 * `onLoad` on. They are deleted before the plugin's first `onDisable` hook, and none can be created
 * from then on.
 *
 * Thread-safe: every member may be called from any thread. Creating an NPC never waits for a
 * region. The NPC appears after a following tick, once its chunk is loaded; it never loads one.
 */
@SurfApiBean
@ApiStatus.NonExtendable
interface SurfNpcs {

    /**
     * A snapshot of the NPCs that are not deleted.
     */
    val all: Collection<Npc>

    /**
     * Returns the NPC called [name], or `null` if there is none.
     */
    operator fun get(name: String): Npc?

    /**
     * Creates an NPC that every player sees.
     *
     * [configure] runs at once on the calling thread. If it throws, no NPC is created.
     *
     * @param name identifies the NPC within the plugin
     * @param location where the NPC stands
     * @param configure sets up the NPC and adds its click handlers
     * @throws IllegalArgumentException if the name is taken
     * @throws IllegalStateException if the plugin is disabled or the server has no NPC support
     */
    fun globalNpc(
        name: String,
        location: NpcLocation,
        configure: NpcBuilder.() -> Unit = {},
    ): GlobalNpc

    /**
     * Creates an NPC that only its viewers see.
     *
     * [configure] runs at once on the calling thread. If it throws, no NPC is created.
     *
     * @param name identifies the NPC within the plugin
     * @param location where the NPC stands
     * @param viewers the UUIDs of the first viewers, who may be offline
     * @param configure sets up the NPC and adds its click handlers
     * @throws IllegalArgumentException if the name is taken
     * @throws IllegalStateException if the plugin is disabled or the server has no NPC support
     */
    fun viewerNpc(
        name: String,
        location: NpcLocation,
        viewers: Set<UUID> = emptySet(),
        configure: NpcBuilder.() -> Unit = {},
    ): ViewerNpc
}
