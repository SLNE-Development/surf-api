package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsViewerRotationBridge
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.server.nms.v26_3.extensions.toNms
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket
import net.minecraft.util.Mth
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import java.util.*
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends the rotation of a viewer as a head and a rotation packet and keeps it, by entity id and
 * viewer, for the position syncs that `V26_3ViewerRotationPacketListener` rewrites.
 *
 * The two packets go out on their own, because a bundle would add delimiter packets.
 */
@NmsUseWithCaution
@Suppress("ClassName")
@NmsComponent
class V26_3SurfPaperNmsViewerRotationBridgeImpl : SurfPaperNmsViewerRotationBridge {

    private val rotationsByEntity = ConcurrentHashMap<Int, EntityRotations>()

    override fun setViewerRotation(entity: Entity, viewer: Player, yaw: Float, pitch: Float) {
        val handle = entity.toNms()
        rotationsByEntity.compute(handle.id) { _, kept ->
            val rotations = kept ?: EntityRotations(handle.uuid)
            rotations.byViewer[viewer.uniqueId] = Rotation(yaw = yaw, pitch = pitch)

            rotations
        }

        val connection = viewer.toNms().connection
        val yawStep = Mth.packDegrees(yaw)
        val rotation = ClientboundMoveEntityPacket.Rot(
            handle.id,
            yawStep,
            Mth.packDegrees(pitch),
            handle.onGround(),
        )

        connection.send(ClientboundRotateHeadPacket(handle, yawStep))
        connection.send(rotation)
    }

    override fun clearViewerRotation(entity: Entity, viewer: Player) {
        rotationsByEntity.computeIfPresent(entity.toNms().id) { _, rotations ->
            rotations.byViewer.remove(viewer.uniqueId)

            rotations.takeUnless { it.byViewer.isEmpty() }
        }
    }

    override fun clearViewerRotations(entity: Entity) {
        val entityUuid = entity.uniqueId
        rotationsByEntity.values.removeIf { it.entityUuid == entityUuid }
    }

    /**
     * The rotation of the entity with [entityId] that the viewer keeps, or `null` without one.
     */
    fun viewerRotation(entityId: Int, viewerUuid: UUID): Rotation? {
        return rotationsByEntity[entityId]?.byViewer?.get(viewerUuid)
    }

    data class Rotation(val yaw: Float, val pitch: Float)

    /**
     * The rotations kept under one entity id. [entityUuid] finds them again once the entity has
     * another id.
     */
    private class EntityRotations(val entityUuid: UUID) {
        val byViewer = ConcurrentHashMap<UUID, Rotation>()
    }
}
