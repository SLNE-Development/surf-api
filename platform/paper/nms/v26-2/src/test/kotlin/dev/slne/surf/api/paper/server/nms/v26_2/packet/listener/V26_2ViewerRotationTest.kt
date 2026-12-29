package dev.slne.surf.api.paper.server.nms.v26_2.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketHandlerDiscovery
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.server.nms.v26_2.bridges.V26_2SurfPaperNmsViewerRotationBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_2.listener.packets.V26_2PacketRegistry
import dev.slne.surf.api.paper.server.nms.v26_2.listener.packets.rawPacketDirectionOf
import io.mockk.every
import io.mockk.mockk
import net.minecraft.SharedConstants
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket
import net.minecraft.server.Bootstrap
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.PositionMoveRotation
import net.minecraft.world.phys.Vec3
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.craftbukkit.entity.CraftPlayer
import java.util.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * The position sync of this version carries the angle of the rotation bridge to its viewer.
 */
@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
class V26_2ViewerRotationTest {

    @Test
    fun `a position sync to the viewer carries the rotation`() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()

        val bridge = V26_2SurfPaperNmsViewerRotationBridgeImpl()
        val packetHandlers = PacketHandlerRegistry(V26_2PacketRegistry())
        PacketHandlerDiscovery(packetHandlers, ::rawPacketDirectionOf)
            .register(Any(), V26_2ViewerRotationPacketListener(bridge))

        val handle = mockk<Entity>()
        every { handle.id } returns ENTITY_ID
        every { handle.uuid } returns UUID.randomUUID()
        every { handle.onGround() } returns false
        val entity = mockk<CraftEntity>()
        every { entity.handleRaw } returns handle

        val serverPlayer = mockk<ServerPlayer>()
        val connection = mockk<ServerGamePacketListenerImpl>(relaxed = true)
        ServerPlayer::class.java.getField("connection").set(serverPlayer, connection)
        val viewerUuid = UUID.randomUUID()
        every { serverPlayer.uuid } returns viewerUuid
        val viewer = mockk<CraftPlayer>()
        every { viewer.handle } returns serverPlayer
        every { viewer.uniqueId } returns viewerUuid

        bridge.setViewerRotation(entity, viewer, yaw = 90f, pitch = 45f)
        val passedOn = packetHandlers.dispatch(
            direction = PacketDirection.CLIENTBOUND,
            packet = ClientboundEntityPositionSyncPacket(
                ENTITY_ID,
                PositionMoveRotation(Vec3.ZERO, Vec3.ZERO, 10f, 20f),
                false,
            ),
            serverPlayer = serverPlayer,
            player = viewer,
        )

        val sync = assertIs<ClientboundEntityPositionSyncPacket>(passedOn)
        assertEquals(90f, sync.values.yRot)
        assertEquals(45f, sync.values.xRot)
    }

    private companion object {
        const val ENTITY_ID = 7
    }
}
