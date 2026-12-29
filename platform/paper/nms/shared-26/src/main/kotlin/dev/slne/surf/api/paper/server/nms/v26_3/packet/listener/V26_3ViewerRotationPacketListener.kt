package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.V26_3SurfPaperNmsViewerRotationBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.nmsPlayer
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket

/**
 * Writes the rotation that a viewer keeps into the position syncs about the entity, which would
 * otherwise turn its body back to the rotation it has on the server.
 */
@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
@NmsComponent
class V26_3ViewerRotationPacketListener(
    private val bridge: V26_3SurfPaperNmsViewerRotationBridgeImpl,
) {

    @PacketHandler
    fun onPositionSync(event: RawPacketEvent<ClientboundEntityPositionSyncPacket>) {
        val player = event.nmsPlayer ?: return
        val packet = event.packet
        val rotation = bridge.viewerRotation(entityId = packet.id, viewerUuid = player.uuid)
            ?: return

        event.packet = ClientboundEntityPositionSyncPacket(
            packet.id,
            packet.position,
            rotation.yaw,
            rotation.pitch,
            packet.onGround,
        )
    }
}
