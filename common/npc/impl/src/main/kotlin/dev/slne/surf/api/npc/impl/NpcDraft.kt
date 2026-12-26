package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcBuilder
import dev.slne.surf.api.npc.NpcInteractEvent

/**
 * Collects the writes of one block: of a builder or of [dev.slne.surf.api.npc.Npc.update].
 *
 * [state] is the state from the start of the block plus the writes of the block. [applyTo] replays
 * only those writes, so the settings the block did not write keep what other threads wrote
 * meanwhile. Writes are accepted only while the block runs, on the thread that runs it.
 */
internal class NpcDraft(
    start: NpcState,
    platform: NpcPlatform,
) : NpcStateSettings(platform), NpcBuilder {

    override var state: NpcState = start
        private set

    val interactHandlers: List<(NpcInteractEvent) -> Unit>
        field = ArrayList<(NpcInteractEvent) -> Unit>()

    private val transforms = ArrayList<(NpcState) -> NpcState>()

    @Volatile
    private var isClosed = false

    /**
     * Runs [block] on this draft and closes it, also if [block] throws.
     */
    fun edit(block: NpcDraft.() -> Unit) {
        try {
            block()
        } finally {
            isClosed = true
        }
    }

    fun applyTo(base: NpcState): NpcState {
        return transforms.fold(base) { result, transform -> transform(result) }
    }

    override fun write(transform: (NpcState) -> NpcState) {
        checkOpen()

        state = transform(state)
        transforms.add(transform)
    }

    override fun onInteract(handler: (NpcInteractEvent) -> Unit) {
        checkOpen()

        interactHandlers.add(handler)
    }

    private fun checkOpen() {
        check(!isClosed) { "The block of this NPC draft has ended." }
    }
}
