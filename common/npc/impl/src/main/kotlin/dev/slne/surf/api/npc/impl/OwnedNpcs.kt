package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.*
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * The NPCs of one plugin.
 *
 * A deleted NPC counts as gone as soon as its state says so, also before [release] removes it.
 *
 * The only lock keeps two creations from taking one name and a creation from slipping past
 * [close]. No plugin or platform code runs under it.
 *
 * @property owner the name of the plugin
 */
@InternalSurfApi
class OwnedNpcs(val owner: String, internal val platform: NpcPlatform) : SurfNpcs {

    private val npcs = ConcurrentHashMap<String, ManagedNpc>()
    private val registrationLock = Any()

    @Volatile
    private var isClosed = false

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
     * Deletes every NPC and refuses new ones from then on.
     */
    fun close() {
        synchronized(registrationLock) {
            isClosed = true
        }

        for (npc in npcs.values) {
            npc.delete()
        }
    }

    internal fun release(npc: ManagedNpc) {
        npcs.remove(npc.name, npc)
    }

    private fun configuredDraft(start: NpcState, configure: NpcBuilder.() -> Unit): NpcDraft {
        checkNotClosed()
        platform.requireAvailable()

        val draft = NpcDraft(start, platform)
        draft.edit(configure)

        return draft
    }

    private fun <T : ManagedNpc> register(npc: T): T {
        synchronized(registrationLock) {
            checkNotClosed()
            require(get(npc.name) == null) {
                "The plugin $owner already has an NPC named ${npc.name}."
            }

            npcs[npc.name] = npc
        }

        return npc
    }

    private fun checkNotClosed() {
        check(!isClosed) { "The NPCs of the plugin $owner are closed." }
    }
}
