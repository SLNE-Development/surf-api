package dev.slne.surf.api.paper.nms.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.spring.SurfApiBean
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.jetbrains.annotations.ApiStatus

/**
 * Turns an entity for single viewers, while the server and every other viewer keep its rotation.
 *
 * A rotation is kept for the entity and the viewer and written into the position syncs that the
 * server sends the viewer about the entity, which would otherwise turn the body back. A rotation
 * that the entity gets on the server still reaches the viewer and replaces it until it is set
 * again.
 *
 * The bridge does not watch the viewer or the entity: clear a rotation once the viewer no longer
 * tracks the entity or the entity is removed.
 *
 * Call [setViewerRotation] on the thread that owns the entity; the other functions are callable
 * from any thread.
 */
@NmsUseWithCaution
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperNmsViewerRotationBridge {

    /**
     * Shows [viewer] the head and body of [entity] at [yaw] and its head at [pitch].
     *
     * The client turns the body of a standing entity only when head and body are more than 50
     * degrees apart. The viewer has to track the entity.
     *
     * @param yaw the yaw in degrees
     * @param pitch the pitch in degrees
     */
    fun setViewerRotation(entity: Entity, viewer: Player, yaw: Float, pitch: Float)

    /**
     * Forgets the rotation of [entity] for [viewer]. Sends nothing: the viewer keeps seeing it
     * until the server sends another rotation.
     */
    fun clearViewerRotation(entity: Entity, viewer: Player)

    /**
     * [clearViewerRotation] for every viewer of [entity].
     *
     * Also forgets the rotations that were set before [entity] got another entity id, as it does
     * when it is teleported into another world.
     */
    fun clearViewerRotations(entity: Entity)
}
