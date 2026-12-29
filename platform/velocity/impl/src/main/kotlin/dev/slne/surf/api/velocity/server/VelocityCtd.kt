package dev.slne.surf.api.velocity.server

import com.velocitypowered.api.network.ProtocolVersion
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
     *
     * The list is built on the event loop of the player, which owns the state of the connection
     * and receives the lists of the backend. A client before 1.13 has no command list and gets
     * nothing.
     */
    fun sendAvailableCommands(player: Player): CompletableFuture<Void> {
        val connected = player as ConnectedPlayer
        if (connected.protocolVersion.lessThan(ProtocolVersion.MINECRAFT_1_13)) {
            return CompletableFuture.completedFuture(null)
        }

        return CompletableFuture
            .supplyAsync({ connected.sendAvailableCommands() }, connected.connection.eventLoop())
            .thenCompose { written -> written }
    }
}
