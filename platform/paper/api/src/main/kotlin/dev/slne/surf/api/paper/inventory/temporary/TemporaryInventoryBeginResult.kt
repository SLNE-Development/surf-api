package dev.slne.surf.api.paper.inventory.temporary

import net.kyori.adventure.key.Key

/**
 * The outcome of `Player.beginTemporaryInventorySession`.
 */
sealed interface TemporaryInventoryBeginResult {

    /**
     * The session began; the player carries the temporary inventory.
     */
    class Started(val session: TemporaryInventorySession) : TemporaryInventoryBeginResult {

        override fun toString(): String = "Started(session=${session.id})"
    }

    /**
     * The player already has a session, so nothing changed.
     *
     * @property key the kind of the session the player already has
     */
    class AlreadyActive(val key: Key) : TemporaryInventoryBeginResult {

        override fun toString(): String = "AlreadyActive(key=${key.asString()})"
    }

    /**
     * An item of the original inventory could not be stored, so nothing changed.
     *
     * @property slot the player inventory slot of the item, in Bukkit's slot order
     * @property cause why the item could not be serialized
     */
    class Unstorable(val slot: Int, val cause: Exception) : TemporaryInventoryBeginResult {

        override fun toString(): String = "Unstorable(slot=$slot, cause=$cause)"
    }

    /**
     * The cursor item and the inputs of the open workstation menu or of the player's own crafting
     * grid do not fit into the inventory.
     *
     * Nothing changed, unless only the inputs of an own crafting grid hidden behind the open view
     * did not fit: the view is then closed, and its cursor item and inputs are in the inventory.
     */
    data object LooseItemsDoNotFit : TemporaryInventoryBeginResult

    /**
     * No session can begin now, for the [reason].
     *
     * Nothing changed, except for [Reason.VIEW_STAYS_OPEN] and for [Reason.OWNER_DISABLED] when the
     * owner was disabled during the fill: those two close an open view, and its cursor item and
     * inputs are then in the inventory.
     *
     * @property reason why no session can begin
     */
    class Unavailable(val reason: Reason) : TemporaryInventoryBeginResult {

        override fun toString(): String = "Unavailable(reason=$reason)"

        /**
         * Why no session can begin.
         *
         * Entries may be added, so a `when` over a reason needs an `else` branch.
         */
        enum class Reason {

            /**
             * The player is dead, offline or no longer in the world.
             */
            PLAYER_UNAVAILABLE,

            /**
             * The owning plugin is disabled or being disabled. If that happens only while the
             * block fills the temporary inventory, the begin is rolled back: the original
             * inventory is restored, but an open view stays closed and its cursor item and inputs
             * stay in the inventory.
             */
            OWNER_DISABLED,

            /**
             * The player's data holds an entry this server cannot read. The player cannot begin
             * any session until that entry is dealt with.
             */
            UNREADABLE_PLAYER_DATA,

            /**
             * The view that follows the close is not the player's own inventory screen, for
             * example because a listener opened another view while the first one closed. The
             * first view is closed, and its cursor item and inputs are in the inventory.
             */
            VIEW_STAYS_OPEN,
        }
    }
}
