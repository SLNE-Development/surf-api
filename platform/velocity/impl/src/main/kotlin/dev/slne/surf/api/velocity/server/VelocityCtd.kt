package dev.slne.surf.api.velocity.server

import com.velocitypowered.api.proxy.Player
import com.velocitypowered.proxy.connection.client.ConnectedPlayer
import java.util.concurrent.CompletableFuture

/**
 * Every use surf-api makes of a member that only Velocity-CTD has.
 *
 * Each member has an entry of the same name in `platform/velocity/VELOCITY-CTD.md`, and no other
 * class of surf-api uses such a member.
 */
internal object VelocityCtd {

    /**
     * Sends [player] the command list again, with the commands of the backend server.
     */
    fun sendAvailableCommands(player: Player): CompletableFuture<Void> {
        return (player as ConnectedPlayer).sendAvailableCommands()
    }
}
