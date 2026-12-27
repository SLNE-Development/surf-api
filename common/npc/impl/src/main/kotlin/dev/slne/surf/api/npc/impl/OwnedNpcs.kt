package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.npc.impl.body.NpcBodies
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * The NPCs of one plugin.
 *
 * A deleted NPC counts as gone as soon as its state says so, also before [release] removes it.
 *
 * @property owner the name of the plugin
 */
@InternalSurfApi
class OwnedNpcs(val owner: String, internal val bodies: NpcBodies) : SurfNpcs {

    private val npcs = ConcurrentHashMap<String, ManagedNpc>()

    override val all: Collection<Npc>
        get() = npcs.values.filterTo(ArrayList()) { !it.isDeleted }

    override fun get(name: String): Npc? = npcs[name]?.takeUnless { it.isDeleted }

    override fun globalNpc(
        name: String,
        location: NpcLocation,
        configure: NpcBuilder.() -> Unit,
    ): GlobalNpc {
        val draft = configuredDraft(NpcState(location), configure)

        return register(ManagedGlobalNpc(this, name, draft))
    }

    override fun viewerNpc(
        name: String,
        location: NpcLocation,
        viewers: Set<UUID>,
        configure: NpcBuilder.() -> Unit,
    ): ViewerNpc {
        val state = NpcState(location = location, viewers = HashSet(viewers))
        val draft = configuredDraft(state, configure)

        return register(ManagedViewerNpc(this, name, draft))
    }

    /**
     * Deletes every NPC.
     */
    fun deleteAll() {
        for (npc in npcs.values) {
            npc.delete()
        }
    }

    internal fun release(npc: ManagedNpc) {
        npcs.remove(npc.name, npc)
    }

    private fun configuredDraft(start: NpcState, configure: NpcBuilder.() -> Unit): NpcDraft {
        bodies.platform.requireAvailable()

        val draft = NpcDraft(start, bodies.platform)
        draft.edit(configure)

        return draft
    }

    private fun <T : ManagedNpc> register(npc: T): T {
        val holder = npcs.compute(npc.name) { _, current ->
            if (current == null || current.isDeleted) npc else current
        }
        require(holder === npc) { "The plugin $owner already has an NPC named ${npc.name}." }

        bodies.add(npc.flush)

        return npc
    }
}
