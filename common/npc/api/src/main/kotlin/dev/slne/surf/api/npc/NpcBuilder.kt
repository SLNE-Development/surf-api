package dev.slne.surf.api.npc

import org.jetbrains.annotations.ApiStatus

/**
 * Sets up a new NPC in the block of [SurfNpcs.globalNpc] or [SurfNpcs.viewerNpc].
 *
 * The block runs on the thread that creates the NPC, and the builder ends with it. Changing
 * anything through the builder afterwards, for example from a click handler, throws an
 * [IllegalStateException].
 */
@NpcDsl
@ApiStatus.NonExtendable
interface NpcBuilder : NpcSettings {

    /**
     * Adds a handler for clicks on the NPC; every call adds another one.
     *
     * Handlers run on the thread that owns the clicking player, in the order in which they were
     * added and before the listeners for [NpcInteractEvent]. A failing handler is logged and does
     * not stop the others. A handler cannot suspend; it launches a coroutine in the plugin's scope
     * for work that does.
     */
    fun onInteract(handler: (NpcInteractEvent) -> Unit)
}
