package dev.slne.surf.api.paper.inventory.temporary

import net.kyori.adventure.key.Key
import org.jetbrains.annotations.ApiStatus
import java.util.*

/**
 * A temporary inventory session: the period in which a player carries a temporary inventory
 * instead of their original inventory.
 *
 * A player has at most one session. `Player.beginTemporaryInventorySession` begins it, and
 * `Player.temporaryInventorySession` returns the active one. The original inventory is stored in
 * the player's persistent data container, so it is saved together with the temporary inventory.
 *
 * Ending the session puts the original inventory back and fires one [TemporaryInventoryEndEvent].
 * Ending an ended session does nothing, so several code paths may end the same session.
 */
@ApiStatus.NonExtendable
interface TemporaryInventorySession {

    val id: UUID

    /**
     * The kind of session, as given when it began.
     */
    val key: Key

    val playerUuid: UUID

    /**
     * Whether the session has not ended yet; readable from any thread.
     */
    val isActive: Boolean

    /**
     * Ends the session and puts the original inventory back.
     *
     * Every slot whose item the server can read again is restored, together with the selected
     * hotbar slot. An item it cannot read, for example one from a removed datapack, stays in the
     * player's data and is logged. The temporary items in the inventory, on the cursor, in the
     * inputs of an open workstation menu and in the player's own crafting grid are discarded and
     * reach listeners through [TemporaryInventoryEndEvent]. A view that hides the grid is closed.
     * The event fires before this function returns.
     *
     * An end in an `InventoryCloseEvent` handler of such a view closes the view again, and Paper
     * fires a second close event for it with the reason `PLUGIN`.
     *
     * If the stored original inventory is damaged as a whole, nothing is restored or discarded: it
     * stays untouched in the player's data and is logged.
     *
     * @return `false` if the session had already ended, on any thread, or if the stored original
     * inventory is damaged
     * @throws IllegalStateException off the thread that owns the player, if the session is active
     */
    fun end(): Boolean

    /**
     * Runs [end] on the thread that owns the player, switching there first.
     *
     * A session that already ended returns `false` at once, without switching threads, so a
     * plugin's disable phase may call it for sessions that ended at shutdown.
     *
     * @return `false` if the session had already ended, the player left before the end ran, or the
     * stored original inventory is damaged
     */
    suspend fun endAsync(): Boolean
}
