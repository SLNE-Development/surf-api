package dev.slne.surf.api.minestom.server.visibility

import dev.slne.surf.api.minestom.server.SurfMinestomServer
import dev.slne.surf.api.minestom.visibility.PlayerVisibility
import net.minestom.server.entity.Entity
import net.minestom.server.entity.Player
import org.springframework.stereotype.Service
import java.util.function.Predicate

/**
 * The [PlayerVisibility] of a server that has the player visibility module.
 *
 * Hands the rules to [PlayerVisibilityFeature] while the server has it installed. Otherwise
 * nobody's view is limited, and the viewer rule is the player's own.
 */
@Service
internal class ManagedPlayerVisibility(private val server: SurfMinestomServer) : PlayerVisibility {

    private val feature: PlayerVisibilityFeature?
        get() = server.feature(PlayerVisibilityFeature.ID) as? PlayerVisibilityFeature

    override fun updateViewerRule(player: Player, predicate: Predicate<in Entity>?) {
        if (feature?.updateViewerRule(player, predicate) != true) {
            player.updateViewerRule(predicate)
        }
    }

    override fun updateViewerRule(player: Player) {
        if (feature?.refreshViewerRule(player) != true) {
            player.updateViewerRule()
        }
    }

    override fun isLimited(player: Player): Boolean = feature?.isLimited(player) == true

    override fun isManaged(player: Player): Boolean = feature?.isManaged(player) == true
}
