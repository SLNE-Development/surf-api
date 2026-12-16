package dev.slne.surf.api.minestom.server.impl.player

import dev.slne.surf.api.minestom.visibility.PlayerVisibility
import net.minestom.server.entity.Entity
import net.minestom.server.entity.Player
import org.springframework.context.annotation.Fallback
import org.springframework.stereotype.Service
import java.util.function.Predicate

/**
 * The [PlayerVisibility] of a server without the player visibility feature: nobody's view is
 * limited, so the viewer rule is the player's own.
 *
 * The feature module declares the bean that replaces it.
 */
@Fallback
@Service
internal class UnmanagedPlayerVisibility : PlayerVisibility {

    override fun updateViewerRule(player: Player, predicate: Predicate<in Entity>?) {
        player.updateViewerRule(predicate)
    }

    override fun updateViewerRule(player: Player) {
        player.updateViewerRule()
    }

    override fun isLimited(player: Player): Boolean = false

    override fun isManaged(player: Player): Boolean = false
}
