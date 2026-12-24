package dev.slne.surf.api.npc

import org.jetbrains.annotations.ApiStatus
import java.util.*

/**
 * A player-like figure with an optional name tag.
 *
 * An NPC is a state. Its body in the world exists only while the NPC is visible and its chunk is
 * loaded, and it can be replaced at any time, so an NPC exposes no entity and no entity id.
 *
 * Thread-safe: every member may be called from any thread. Reads return the latest state at once.
 * Changes, [teleport], [playAnimation] and [delete] included, never wait for a region, and players
 * see them after a following tick. Changes to a deleted NPC do nothing, and reads keep returning
 * its last state.
 */
@ApiStatus.NonExtendable
interface Npc : NpcSettings {

    /**
     * The name that identifies the NPC within its plugin.
     */
    val name: String

    /**
     * Where the NPC stands.
     */
    val location: NpcLocation

    /**
     * Whether [delete] was called or the owning plugin was disabled.
     */
    val isDeleted: Boolean

    /**
     * Applies all changes that [changes] makes as one.
     *
     * [changes] runs at once on the calling thread, without a lock. It reads the state from its
     * start plus its own writes. Afterwards only the settings it wrote are merged: concurrent
     * updates of different settings both apply, and the last one wins for the same setting, so
     * `scale = scale * 2` from two threads can double the scale only once. If [changes] throws,
     * nothing changes. Writing a single setting outside a block is an update of that setting.
     */
    fun update(changes: NpcSettings.() -> Unit)

    /**
     * Moves the NPC, also to another world.
     *
     * A new position replaces the body; a new yaw or pitch alone turns it. No chunk is loaded: in
     * an unloaded chunk or world the NPC appears once that loads.
     */
    fun teleport(location: NpcLocation)

    /**
     * Plays [animation] once. It is dropped while the NPC has no body.
     */
    fun playAnimation(animation: NpcAnimation)

    /**
     * Removes the NPC for good and frees its name at once.
     *
     * @return `false` if the NPC was already deleted
     */
    fun delete(): Boolean
}

/**
 * An NPC that every player sees.
 */
@ApiStatus.NonExtendable
interface GlobalNpc : Npc

/**
 * An NPC that only its viewers see.
 *
 * A viewer is remembered by UUID and stays one after disconnecting.
 */
@ApiStatus.NonExtendable
interface ViewerNpc : Npc {

    /**
     * A snapshot of the UUIDs of the viewers, who may be offline.
     */
    val viewers: Set<UUID>

    /**
     * Lets the player see the NPC.
     *
     * @return `false` if nothing changed, for example because the player already is a viewer
     */
    fun addViewer(playerUuid: UUID): Boolean

    /**
     * Hides the NPC from the player.
     *
     * Clicks of the player are ignored as soon as this returns; the NPC disappears after a
     * following tick.
     *
     * @return `false` if nothing changed, for example because the player is no viewer
     */
    fun removeViewer(playerUuid: UUID): Boolean
}
