package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import ca.spottedleaf.moonrise.common.util.TickThread
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsPortalBridge
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.server.nms.v26_3.extensions.toNms
import io.papermc.paper.math.BlockPosition
import net.minecraft.core.Direction
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.util.BoundingBox
import kotlin.jvm.optionals.getOrNull

@NmsUseWithCaution
@Suppress("ClassName", "UnstableApiUsage")
@NmsComponent
class V26_3SurfPaperNmsPortalBridgeImpl : SurfPaperNmsPortalBridge {

    override fun findNearestNetherPortal(
        world: World,
        position: BlockPosition,
        searchRadius: Int,
        bounds: BoundingBox?,
    ): Location? {
        val level = world.toNms()
        TickThread.ensureTickThread(
            level,
            position.blockX() shr 4,
            position.blockZ() shr 4,
            "Cannot search for portals asynchronously",
        )

        val found = level.portalForcer
            .findClosestPortalPosition(position.toNms(), level.worldBorder, searchRadius)
            .getOrNull() ?: return null

        if (!bounds.containsBlockColumn(x = found.x, z = found.z)) {
            return null
        }

        return Location(world, found.x + 0.5, found.y.toDouble(), found.z + 0.5)
    }

    override fun createNetherPortal(
        world: World,
        position: BlockPosition,
        axisX: Boolean,
        creationRadius: Int,
    ): Location? {
        val level = world.toNms()
        TickThread.ensureTickThread(
            level,
            position.blockX() shr 4,
            position.blockZ() shr 4,
            "Cannot create portals asynchronously",
        )

        val axis = if (axisX) Direction.Axis.X else Direction.Axis.Z
        val rectangle = level.portalForcer
            .createPortal(position.toNms(), axis, null, creationRadius)
            .getOrNull() ?: return null

        val corner = rectangle.minCorner
        val width = rectangle.axis1Size

        return Location(
            world,
            corner.x + if (axisX) width / 2.0 else 0.5,
            corner.y.toDouble(),
            corner.z + if (axisX) 0.5 else width / 2.0,
        )
    }
}

/**
 * Whether the block column at [x], [z] lies within the half-open XZ extent of this box.
 *
 * A `null` box contains every column; the Y extent is ignored.
 */
internal fun BoundingBox?.containsBlockColumn(x: Int, z: Int): Boolean {
    if (this == null) return true

    return x >= minX && x < maxX && z >= minZ && z < maxZ
}
