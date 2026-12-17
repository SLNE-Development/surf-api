package dev.slne.surf.api.minestom.server.visibility

import dev.slne.surf.api.minestom.extension.addListener
import dev.slne.surf.api.minestom.server.SurfMinestomFeature
import dev.slne.surf.api.minestom.server.SurfMinestomServer
import dev.slne.surf.api.minestom.server.SurfMinestomServerBuilder
import dev.slne.surf.api.minestom.server.SurfMinestomServerDsl
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import net.minestom.server.entity.Entity
import net.minestom.server.entity.Player
import net.minestom.server.event.player.AsyncPlayerConfigurationEvent
import net.minestom.server.event.player.PlayerDisconnectEvent
import net.minestom.server.event.player.PlayerSpawnEvent
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.function.Predicate

/**
 * Configures [withPlayerVisibility].
 */
@SurfMinestomServerDsl
class PlayerVisibilityFeatureBuilder internal constructor() {

    /**
     * How many players a player sees at most while the limit is active.
     */
    var maxVisible: Int = 50

    /**
     * The limit activates once at least this many players would be visible.
     */
    var activateAt: Int = 60

    /**
     * The limit deactivates once fewer than this many players would be visible.
     */
    var deactivateBelow: Int = 45

    /**
     * How often, in ticks, the visible players of every player are selected anew.
     */
    var refreshIntervalTicks: Int = 5

    /**
     * Distance multiplier for players that are already visible, so that they are not swapped
     * for players that are only slightly closer. `1.0` disables the bias.
     */
    var retentionDistanceFactor: Double = 0.9

    internal fun validate() {
        require(maxVisible > 0) { "maxVisible must be greater than 0" }
        require(activateAt >= maxVisible) {
            "activateAt must be greater than or equal to maxVisible"
        }
        require(deactivateBelow in 1..maxVisible && deactivateBelow < activateAt) {
            "deactivateBelow must be between 1 and maxVisible, and less than activateAt"
        }
        require(refreshIntervalTicks > 0) { "refreshIntervalTicks must be greater than 0" }
        require(retentionDistanceFactor > 0.0 && retentionDistanceFactor <= 1.0) {
            "retentionDistanceFactor must be between 0.0 and 1.0"
        }
    }
}

/**
 * Limits how many players each player sees at once to the nearest ones.
 *
 * The feature owns the viewer rule and the viewable rule of every player from their first
 * configuration on. Restrict what a player sees through
 * [dev.slne.surf.api.minestom.visibility.PlayerVisibility.updateViewerRule]; calling
 * `Player#updateViewerRule` directly removes the limit for that player.
 */
@InternalSurfApi
class PlayerVisibilityFeature internal constructor(
    private val settings: PlayerVisibilityFeatureBuilder,
) : SurfMinestomFeature {

    override val id: String = ID

    private val handlers = ConcurrentHashMap<UUID, PlayerVisibilityHandler>()
    private val service = PlayerVisibilityService(settings) { player -> handler(player) }

    @Volatile
    private var isRunning = false

    override fun load(api: SurfMinestomServer) {
        isRunning = true

        api.eventNode.addListener<AsyncPlayerConfigurationEvent> { event ->
            handlerFor(event.player)
        }

        api.eventNode.addListener<PlayerSpawnEvent> { event ->
            if (!event.isFirstSpawn) return@addListener

            handlerFor(event.player)
        }

        api.eventNode.addListener<PlayerDisconnectEvent> { event ->
            val player = event.player
            val handler = handler(player) ?: return@addListener

            if (handlers.remove(player.uuid, handler)) {
                handler.close()
            }
        }
    }

    override fun enable(api: SurfMinestomServer) {
        service.start()
    }

    override fun disable(api: SurfMinestomServer) {
        isRunning = false
        service.stop()
        handlers.values.forEach(PlayerVisibilityHandler::close)
        handlers.clear()
    }

    internal fun handler(player: Player): PlayerVisibilityHandler? {
        return handlers[player.uuid]?.takeIf { it.isFor(player) }
    }

    /**
     * Returns the handler of [player], creating and initializing it when it does not exist yet.
     *
     * The handler is created during the first configuration, before [player] is registered in an
     * entity tracker, so that no player is shown before the limit applies. Requests that arrive
     * earlier create it on demand. A handler left over from an earlier connection with the same
     * UUID is replaced and closed. Returns `null` for a player that is no longer online.
     */
    private fun handlerFor(player: Player): PlayerVisibilityHandler? {
        handler(player)?.let { return it }
        if (!player.isOnline) return null

        val created = PlayerVisibilityHandler(player)
        var stale: PlayerVisibilityHandler? = null
        val current = handlers.compute(player.uuid) { _, existing ->
            if (existing != null && existing.isFor(player)) {
                existing
            } else {
                stale = existing
                created
            }
        }

        stale?.close()

        if (current === created) {
            created.init()
        }

        return current
    }

    /**
     * Takes over the viewer rule [predicate] of [player].
     *
     * @return whether the rule was taken over, `false` to let the player apply it itself
     */
    internal fun updateViewerRule(player: Player, predicate: Predicate<in Entity>?): Boolean {
        if (!isRunning) return false

        val handler = handlerFor(player) ?: return false

        handler.requestRule(predicate)

        return true
    }

    /**
     * Takes over the refresh of the viewer rule of [player].
     *
     * @return whether the refresh was taken over
     */
    internal fun refreshViewerRule(player: Player): Boolean {
        if (!isRunning) return false

        val handler = handlerFor(player) ?: return false

        handler.requestRuleRefresh()

        return true
    }

    internal fun isLimited(player: Player): Boolean {
        return isRunning && handler(player)?.visibilityLimited == true
    }

    internal fun isManaged(player: Player): Boolean = isRunning && handler(player) != null

    @InternalSurfApi
    companion object {
        const val ID = "player-visibility"
    }
}

/**
 * Installs the player visibility limit.
 *
 * @throws IllegalArgumentException If the settings violate their documented constraints.
 * @see PlayerVisibilityFeature
 */
fun SurfMinestomServerBuilder.withPlayerVisibility(
    block: PlayerVisibilityFeatureBuilder.() -> Unit = {},
) {
    val settings = PlayerVisibilityFeatureBuilder().apply(block)
    settings.validate()
    install(PlayerVisibilityFeature(settings))
}
