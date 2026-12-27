package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.impl.body.NpcFlush
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.*
import java.util.concurrent.atomic.AtomicReference

/**
 * An NPC of [npcs]: its state and what stays with it for its whole life.
 *
 * The state sits in one atomic reference. Every read comes from it, and every write replaces it
 * without a lock and then requests a flush. The state of a deleted NPC never changes again.
 */
@InternalSurfApi
abstract class ManagedNpc internal constructor(
    private val npcs: OwnedNpcs,
    override val name: String,
    draft: NpcDraft,
) : NpcStateSettings(npcs.bodies.platform), Npc {

    private val current = AtomicReference(draft.state)

    internal val flush = NpcFlush(this, npcs.bodies)

    /**
     * The name of the plugin that owns the NPC.
     */
    internal val owner: String
        get() = npcs.owner

    /**
     * The click handlers of the builder, in the order in which they were added.
     */
    val interactHandlers: List<(NpcInteractEvent) -> Unit> = draft.interactHandlers

    override val state: NpcState
        get() = current.get()

    override val location: NpcLocation
        get() = state.location

    override val isDeleted: Boolean
        get() = state.isDeleted

    override fun update(changes: NpcSettings.() -> Unit) {
        val draft = NpcDraft(state, platform)
        draft.edit(changes)

        write(draft::applyTo)
    }

    override fun teleport(location: NpcLocation) {
        write { it.copy(location = location) }
    }

    override fun playAnimation(animation: NpcAnimation) {
        flush.play(animation)
    }

    override fun delete(): Boolean {
        val replaced = replaceState { it.copy(isDeleted = true) }
        if (replaced.isDeleted) return false

        npcs.release(this)

        return true
    }

    override fun write(transform: (NpcState) -> NpcState) {
        replaceState(transform)
    }

    /**
     * Replaces the state with [transform] of it, unless the NPC is deleted.
     *
     * @return the state that was current before
     */
    internal fun replaceState(transform: (NpcState) -> NpcState): NpcState {
        val replaced = current.getAndUpdate { if (it.isDeleted) it else transform(it) }

        if (!replaced.isDeleted) {
            npcs.bodies.changed(flush)
        }

        return replaced
    }
}

internal class ManagedGlobalNpc(
    npcs: OwnedNpcs,
    name: String,
    draft: NpcDraft,
) : ManagedNpc(npcs, name, draft), GlobalNpc

internal class ManagedViewerNpc(
    npcs: OwnedNpcs,
    name: String,
    draft: NpcDraft,
) : ManagedNpc(npcs, name, draft), ViewerNpc {

    override val viewers: Set<UUID>
        get() = state.viewers

    override fun addViewer(playerUuid: UUID): Boolean {
        val replaced = replaceState { it.copy(viewers = it.viewers + playerUuid) }

        return !replaced.isDeleted && playerUuid !in replaced.viewers
    }

    override fun removeViewer(playerUuid: UUID): Boolean {
        val replaced = replaceState { it.copy(viewers = it.viewers - playerUuid) }

        return !replaced.isDeleted && playerUuid in replaced.viewers
    }
}
