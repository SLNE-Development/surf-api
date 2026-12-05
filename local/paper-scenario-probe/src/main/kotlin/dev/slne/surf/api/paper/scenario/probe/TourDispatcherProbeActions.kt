package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.region.TickThreadGuard
import dev.slne.surf.api.spring.SpringComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.entity.Player

/**
 * `dispatchers <player>`: runs a block on each of the plugin's dispatchers and replies, as
 * `key=value` words, whether the thread owns what the dispatcher promises.
 *
 * The words are `global`, `region`, `entity`, `async` (off every tick thread), `guardEntity`
 * (`ok` when [TickThreadGuard] accepts the entity's thread), `guardAsync` (the exception that
 * [TickThreadGuard] throws off the tick threads), and, after the player teleported
 * [REGION_DISTANCE_BLOCKS] blocks east into another region with the dispatcher taken before the
 * teleport, `entityAfterTeleport`, `regionAfterTeleport` and `moved`.
 */
@SpringComponent
class DispatchersProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val guard: TickThreadGuard,
) : ProbeAction {

    override val name = "dispatchers"

    override suspend fun run(arguments: List<String>): String {
        return tourAction(name) {
            val player = server.onlinePlayer(arguments.single())
            val entityDispatcher = dispatchers.entity(player)
            val origin = withContext(entityDispatcher) { player.location }
            val results = linkedMapOf<String, String>()

            results["global"] = withContext(dispatchers.main) {
                server.isGlobalTickThread.toString()
            }
            results["region"] = withContext(dispatchers.region(origin)) {
                server.isOwnedByCurrentRegion(origin).toString()
            }
            results["entity"] = withContext(entityDispatcher) {
                server.isOwnedByCurrentRegion(player).toString()
            }
            results["async"] = withContext(dispatchers.async) {
                (!server.isPrimaryThread &&
                    !server.isGlobalTickThread &&
                    !server.isOwnedByCurrentRegion(origin)).toString()
            }
            results["guardEntity"] = withContext(entityDispatcher) {
                guard.ensureTickThread(player, "the tour's entity check")
                "ok"
            }
            results["guardAsync"] = withContext(dispatchers.async) {
                try {
                    guard.ensureTickThread(player, "the tour's async check")
                    "none"
                } catch (failure: Exception) {
                    failure.javaClass.simpleName
                }
            }

            results.putAll(teleportAcrossRegions(player, origin, entityDispatcher))

            results.entries.joinToString(" ") { (key, value) -> "$key=$value" }
        }
    }

    private suspend fun teleportAcrossRegions(
        player: Player,
        origin: Location,
        entityDispatcher: CoroutineDispatcher,
    ): Map<String, String> {
        val destination = origin.clone().add(REGION_DISTANCE_BLOCKS, 0.0, 0.0)
        val teleport = withContext(entityDispatcher) { player.teleportAsync(destination) }

        check(teleport.await()) { "The teleport of ${player.name} was cancelled." }

        val isEntityOwned = withContext(entityDispatcher) {
            server.isOwnedByCurrentRegion(player).toString()
        }
        val isRegionOwned = withContext(dispatchers.region(destination)) {
            server.isOwnedByCurrentRegion(destination).toString()
        }
        val moved = withContext(entityDispatcher) {
            (player.location.x - origin.x > REGION_DISTANCE_BLOCKS / 2).toString()
        }

        return mapOf(
            "entityAfterTeleport" to isEntityOwned,
            "regionAfterTeleport" to isRegionOwned,
            "moved" to moved,
        )
    }

    companion object {
        const val REGION_DISTANCE_BLOCKS = 1024.0
    }
}
