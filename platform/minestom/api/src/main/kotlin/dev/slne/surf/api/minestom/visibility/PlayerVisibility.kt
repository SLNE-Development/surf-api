package dev.slne.surf.api.minestom.visibility

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import net.minestom.server.entity.Entity
import net.minestom.server.entity.Player
import org.jetbrains.annotations.ApiStatus
import java.util.function.Predicate

/**
 * Restricts what players see.
 *
 * When the server limits how many players a player sees at once, it owns the viewer rule of every
 * player, the predicate that decides which entities the player sees. Restrict what a player sees
 * through [updateViewerRule] instead of `Player#updateViewerRule`, which would remove the limit for
 * that player. Without such a limit, these functions simply update the player's viewer rule.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface PlayerVisibility {

    /**
     * Restricts the entities [player] sees to those [predicate] accepts, on top of the limit of
     * nearest players. `null` lifts the restriction.
     */
    fun updateViewerRule(player: Player, predicate: Predicate<in Entity>?)

    /**
     * Re-evaluates the viewer rule of [player], like `Player#updateViewerRule()`.
     */
    fun updateViewerRule(player: Player)

    /**
     * Whether the limit currently restricts the players [player] sees.
     */
    fun isLimited(player: Player): Boolean

    /**
     * Whether the server's visibility limit owns the viewer and viewable rules of [player].
     */
    fun isManaged(player: Player): Boolean

    @InternalSurfApi
    companion object {

        /**
         * The server's player visibility, for the player class of surf-api.
         */
        @InternalSurfApi
        val instance by surfBean<PlayerVisibility>()
    }
}
