package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcAnimation
import dev.slne.surf.api.npc.NpcLocation
import dev.slne.surf.api.shared.api.util.InternalSurfApi

/**
 * The server that NPCs live on, implemented by each platform.
 */
@InternalSurfApi
interface NpcPlatform {

    /**
     * Checks that the server supports NPCs. Callable from any thread.
     *
     * @throws IllegalStateException if it does not
     */
    fun requireAvailable()

    /**
     * Returns a copy of [item] that later changes to [item] do not affect. Callable from any
     * thread.
     */
    fun copyItem(item: Any): Any

    /**
     * Whether the chunk of [location] is loaded. Callable from any thread.
     */
    fun isChunkLoaded(location: NpcLocation): Boolean

    /**
     * Runs [task] on the thread that owns [location].
     *
     * @return `false` if [task] was not scheduled
     */
    fun execute(location: NpcLocation, task: () -> Unit): Boolean

    /**
     * Creates the body of [npc] as [state] describes it. Called on the thread that owns the
     * location of [state].
     *
     * @return the body, or `null` if the server refused it
     */
    fun spawn(npc: ManagedNpc, state: NpcState): NpcBody?
}

/**
 * The entities that show one NPC. [apply], [play] and [remove] run on the thread that owns them.
 */
@InternalSurfApi
interface NpcBody {

    /**
     * Whether the body is still in the world as it was spawned. Readable from any thread.
     */
    val isIntact: Boolean

    /**
     * Runs [task] on the thread that owns the body, or [retired] if the body is gone before that.
     *
     * @return `false` if neither will run
     */
    fun execute(task: () -> Unit, retired: () -> Unit): Boolean

    fun apply(change: NpcStateChange)

    fun play(animation: NpcAnimation)

    fun remove()
}
