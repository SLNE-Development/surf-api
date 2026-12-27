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
     * Runs [task] later on the thread that owns [location], also while the chunk there is not
     * loaded. Callable from any thread.
     *
     * An accepted task has to run: until it does, its NPC gets no other flush. A call that throws
     * has accepted none.
     *
     * @return `false` if [task] will never run, for example while the world does not exist or
     *   the server runs no tasks
     */
    fun execute(location: NpcLocation, task: () -> Unit): Boolean

    /**
     * Creates the body of [npc] as [state] describes it. Called on the thread that owns the
     * location of [state].
     *
     * A spawn that is refused or fails leaves no entity behind.
     *
     * @return the body, or `null` if the server refused it
     */
    fun spawn(npc: ManagedNpc, state: NpcState): NpcBody?

    /**
     * Runs [task] every [periodTicks] server ticks, on any thread, for as long as the server runs.
     *
     * It is called once, by [dev.slne.surf.api.npc.impl.body.NpcBodies] with its first NPC, on any
     * thread and possibly before the server can run tasks; the first run then follows once it can.
     * The task repairs the bodies, so an NPC whose flush could not be scheduled relies on it.
     */
    fun scheduleRepeating(periodTicks: Int, task: () -> Unit)
}

/**
 * The entities that show one NPC. [apply], [play] and [remove] run on the thread that owns them.
 *
 * The platform removes the entities of a body when their chunk unloads, so that they cannot come
 * back with the chunk.
 */
@InternalSurfApi
interface NpcBody {

    /**
     * Whether the body is still in the world, complete and where it was spawned. Readable from any
     * thread.
     */
    val isIntact: Boolean

    /**
     * Runs [task] later on the thread that owns the body, or [retired] if the body is gone before
     * that. Exactly one of the two runs once. Callable from any thread.
     *
     * @return `false` if neither will run, because the body is gone or the server runs no tasks
     */
    fun execute(task: () -> Unit, retired: () -> Unit): Boolean

    /**
     * Brings the body in line with [NpcStateChange.state]. Every flush of an intact body calls it,
     * also when nothing differs.
     */
    fun apply(change: NpcStateChange)

    fun play(animation: NpcAnimation)

    /**
     * Removes what is left of the body. A body that is gone is removed too, then on the thread that
     * owns the location it was spawned at, or, if that one takes no task, on the thread that owns
     * the location of the NPC.
     */
    fun remove()
}
