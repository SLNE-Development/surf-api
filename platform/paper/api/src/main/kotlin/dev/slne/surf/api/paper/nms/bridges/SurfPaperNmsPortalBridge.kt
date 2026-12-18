@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.nms.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.spring.SurfApiBean
import io.papermc.paper.math.BlockPosition
import org.bukkit.Location
import org.bukkit.World
import org.bukkit.util.BoundingBox
import org.jetbrains.annotations.ApiStatus

@NmsUseWithCaution
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperNmsPortalBridge {

    /**
     * Finds the nether portal block closest to [position] using the vanilla exit portal search
     * (the server's point-of-interest lookup, as run for every regular portal travel).
     *
     * The result is additionally required to lie within the XZ extent of [bounds], half-open: a
     * portal block qualifies when `minX <= x < maxX` and `minZ <= z < maxZ`. The Y extent of
     * [bounds] is ignored. A closest portal outside the extent yields `null`.
     *
     * Must be called from the thread owning the region around the position.
     *
     * @param searchRadius the horizontal search radius in blocks
     * @param bounds the extent the portal must lie in, or `null` to accept any position
     * @return the center of the closest portal block, or `null` when none exists or the closest
     * one lies outside [bounds]
     */
    fun findNearestNetherPortal(
        world: World,
        position: BlockPosition,
        searchRadius: Int,
        bounds: BoundingBox? = null,
    ): Location?

    /**
     * Creates a nether portal near [position] using the vanilla placement algorithm.
     *
     * A suitable spot is searched within [creationRadius] blocks; when none exists the portal is
     * force-created at the position with a small obsidian platform. The
     * server fires [org.bukkit.event.world.PortalCreateEvent] with reason `NETHER_PAIR` as part
     * of the creation.
     *
     * Must be called from the thread owning the region around the position.
     *
     * @param axisX whether the portal is oriented along the X axis
     * @return a spawn location centered inside the created portal, or `null` when the creation
     * failed or its event was cancelled
     */
    fun createNetherPortal(
        world: World,
        position: BlockPosition,
        axisX: Boolean,
        creationRadius: Int,
    ): Location?
}
