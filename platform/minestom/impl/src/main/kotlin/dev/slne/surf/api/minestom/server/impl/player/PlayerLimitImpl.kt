package dev.slne.surf.api.minestom.server.impl.player

import dev.slne.surf.api.minestom.extension.ConnectionManager
import dev.slne.surf.api.minestom.player.PlayerLimit
import org.springframework.stereotype.Service

@Service
internal class PlayerLimitImpl : PlayerLimit {

    @Volatile
    private var limit: Int? = null

    override var maxPlayers: Int?
        get() = limit
        set(value) {
            require(value == null || value > 0) {
                "maxPlayers must be greater than zero, was $value"
            }
            limit = value
        }

    override val playerCount: Int
        get() = ConnectionManager.onlinePlayerCount + ConnectionManager.configPlayers.size

    override val isFull: Boolean
        get() = limit?.let { playerCount >= it } ?: false
}
