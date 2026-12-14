@file:OptIn(NmsUseWithCaution::class)

package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsEntityBridge
import dev.slne.surf.api.spring.SpringComponent
import io.papermc.paper.math.Position
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import org.bukkit.Location
import org.bukkit.Server
import org.bukkit.World
import org.bukkit.entity.Entity
import org.bukkit.entity.EntityType

/**
 * `fr0460-restore-vehicle <world> <fromX> <fromZ> <toX> <toZ>`: captures a boat with two armor
 * stand passengers at the first column, removes it, and restores the capture at the second column
 * through the entity bridge, on the thread that owns the target.
 *
 * Replies `passengers=<count> distance=<largest distance of a passenger to the boat>` right after
 * the restore, or `threw <exception>: <message>` when the restore failed.
 */
@SpringComponent
class RestoreVehicleProbe(
    private val server: Server,
    private val dispatchers: PaperDispatchers,
    private val bridge: SurfPaperNmsEntityBridge,
) : ProbeAction {

    override val name = "fr0460-restore-vehicle"

    override suspend fun run(arguments: List<String>): String {
        val (worldName, fromX, fromZ, toX, toZ) = arguments
        val world = server.getWorld(worldName)
            ?: throw IllegalArgumentException("no world $worldName")
        val source = Location(world, fromX.toDouble(), Y, fromZ.toDouble())
        val target = Location(world, toX.toDouble(), Y, toZ.toDouble())

        world.getChunkAtAsync(source).await()
        world.getChunkAtAsync(target).await()

        val nbt = withContext(dispatchers.region(source)) { captureAndRemove(source) }

        return withContext(dispatchers.region(target)) { restoreAndDescribe(world, nbt, target) }
    }

    private fun captureAndRemove(location: Location): ByteArray {
        val world = location.world
        val boat = world.spawnEntity(location, EntityType.OAK_BOAT)
        val passengers = List(PASSENGERS) { world.spawnEntity(location, EntityType.ARMOR_STAND) }

        for (passenger in passengers) {
            boat.addPassenger(passenger)
        }

        val nbt = bridge.captureVehicleNbt(boat)

        removeWithPassengers(boat)

        return nbt
    }

    private fun restoreAndDescribe(world: World, nbt: ByteArray, target: Location): String {
        val boat = try {
            bridge.restoreVehicle(
                world,
                nbt,
                Position.fine(target.x, target.y, target.z),
                yaw = 0f,
                pitch = 0f,
            )
        } catch (failure: Exception) {
            return "threw ${failure.javaClass.simpleName}: ${failure.message}"
        }

        if (boat == null) return "threw null: the bridge returned no entity"

        val passengers = boat.passengers
        val distance = passengers.maxOfOrNull { it.location.distance(boat.location) } ?: 0.0

        removeWithPassengers(boat)

        return "passengers=${passengers.size} distance=$distance"
    }

    private fun removeWithPassengers(boat: Entity) {
        for (passenger in boat.passengers) {
            passenger.remove()
        }

        boat.remove()
    }

    private companion object {
        const val Y = 64.0
        const val PASSENGERS = 2
    }
}
