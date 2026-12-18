package dev.slne.surf.api.core

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import org.jetbrains.annotations.ApiStatus
import java.util.*

/**
 * The main API class for the SurfCoreApi.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfApiCore {

    /**
     * Sends a player to a specified server.
     *
     * Behaviour per platform:
     * - Paper and Minestom send a `Connect` plugin message to the proxy and do nothing when the
     *   player is not online.
     * - Velocity opens a connection request and does nothing when the player is not online or no
     *   server is registered under [server].
     * - Standalone has no players and throws [UnsupportedOperationException].
     *
     * @param playerUuid the UUID of the player to send
     * @param server     the name of the server to send the player to
     */
    fun sendPlayerToServer(playerUuid: UUID, server: String)

    /**
     * Returns the platform-specific player object of the online player, or `null` when the player
     * is not online. Standalone has no players and always returns `null`.
     */
    @InternalSurfApi
    fun getPlayer(playerUuid: UUID): Any?

    @InternalSurfApi
    companion object {

        /**
         * The instance of the SurfCoreApi.
         */
        @InternalSurfApi
        val instance by surfBean<SurfApiCore>()
    }
}