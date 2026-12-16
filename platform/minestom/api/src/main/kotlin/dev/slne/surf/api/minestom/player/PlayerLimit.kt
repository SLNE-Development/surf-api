package dev.slne.surf.api.minestom.player

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import org.jetbrains.annotations.ApiStatus

/**
 * How many players this server admits.
 *
 * A player who would exceed [maxPlayers] is refused while joining, which a listener of
 * [dev.slne.surf.api.minestom.player.event.AsyncPlayerCountEvent] can override. The limit is also
 * reported on the server list.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface PlayerLimit {

    /**
     * The number of players the server admits, or `null` when it admits any number.
     *
     * @throws IllegalArgumentException if the new value is not greater than zero
     */
    var maxPlayers: Int?

    /**
     * The number of connected players, counting those still in the configuration phase.
     */
    val playerCount: Int

    /**
     * Whether [playerCount] has reached [maxPlayers].
     */
    val isFull: Boolean

    @InternalSurfApi
    companion object {

        /**
         * The server's player limit, for the runtime of the Minestom server.
         */
        @InternalSurfApi
        val instance by surfBean<PlayerLimit>()
    }
}
