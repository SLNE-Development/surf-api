package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketHandlerDiscovery
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.V26_3SurfPaperNmsViewerRotationBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.rawPacketDirectionOf
import io.mockk.every
import io.mockk.mockk
import net.minecraft.SharedConstants
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket
import net.minecraft.network.protocol.game.ClientboundMoveEntityPacket
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket
import net.minecraft.server.Bootstrap
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.PositionPath
import net.minecraft.world.phys.Vec3
import org.bukkit.craftbukkit.entity.CraftEntity
import org.bukkit.craftbukkit.entity.CraftPlayer
import java.util.*
import kotlin.test.*

/**
 * A viewer is sent the angle of the rotation bridge, and the position syncs that the server sends
 * that viewer carry it.
 */
@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
class V26_3ViewerRotationTest {

    private val bridge = V26_3SurfPaperNmsViewerRotationBridgeImpl()
    private val packetHandlers = PacketHandlerRegistry(V26_3PacketRegistry())

    @BeforeTest
    fun registerListener() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
        PacketHandlerDiscovery(packetHandlers, ::rawPacketDirectionOf)
            .register(Any(), V26_3ViewerRotationPacketListener(bridge))
    }

    @Test
    fun `setting a rotation sends the head and the body of the entity to the viewer`() {
        val viewer = Viewer()

        bridge.setViewerRotation(entity(), viewer.player, yaw = 90f, pitch = 45f)

        assertEquals(2, viewer.sent.size)
        assertEquals(90f, assertIs<ClientboundRotateHeadPacket>(viewer.sent[0]).yHeadRot)
        val rotation = assertIs<ClientboundMoveEntityPacket.Rot>(viewer.sent[1])
        assertEquals(90f, rotation.getYRot())
        assertEquals(45f, rotation.getXRot())
    }

    @Test
    fun `a position sync to the viewer carries the rotation`() {
        val viewer = Viewer()
        bridge.setViewerRotation(entity(), viewer.player, yaw = 90f, pitch = 45f)

        val sync = viewer.receive(sync())

        assertEquals(90f, sync.yRot)
        assertEquals(45f, sync.xRot)
    }

    @Test
    fun `a position sync of another entity or to another viewer is left alone`() {
        val viewer = Viewer()
        val other = Viewer()
        bridge.setViewerRotation(entity(), viewer.player, yaw = 90f, pitch = 45f)
        val syncOfOtherEntity = sync(entityId = ENTITY_ID + 1)
        val syncToOtherViewer = sync()

        assertSame(syncOfOtherEntity, viewer.receive(syncOfOtherEntity))
        assertSame(syncToOtherViewer, other.receive(syncToOtherViewer))
    }

    @Test
    fun `a cleared rotation is no longer written`() {
        val viewer = Viewer()
        val other = Viewer()
        bridge.setViewerRotation(entity(), viewer.player, yaw = 90f, pitch = 45f)
        bridge.setViewerRotation(entity(), other.player, yaw = -90f, pitch = 0f)
        val sync = sync()

        bridge.clearViewerRotation(entity(), viewer.player)

        assertSame(sync, viewer.receive(sync))
        assertEquals(-90f, other.receive(sync).yRot)

        bridge.clearViewerRotations(entity())

        assertSame(sync, other.receive(sync))
    }

    @Test
    fun `clearing an entity that got another id forgets the rotations set before`() {
        val viewer = Viewer()
        bridge.setViewerRotation(entity(), viewer.player, yaw = 90f, pitch = 45f)
        val sync = sync()

        bridge.clearViewerRotations(entity(entityId = ENTITY_ID + 1))

        assertSame(sync, viewer.receive(sync))
    }

    private fun entity(entityId: Int = ENTITY_ID): CraftEntity {
        val handle = mockk<Entity>()
        every { handle.id } returns entityId
        every { handle.uuid } returns ENTITY_UUID
        every { handle.onGround() } returns false

        val entity = mockk<CraftEntity>()
        every { entity.handleRaw } returns handle
        every { entity.uniqueId } returns ENTITY_UUID

        return entity
    }

    private fun sync(entityId: Int = ENTITY_ID): ClientboundEntityPositionSyncPacket {
        return ClientboundEntityPositionSyncPacket(
            entityId,
            PositionPath.of(Vec3.ZERO),
            10f,
            20f,
            false,
        )
    }

    private inner class Viewer {
        private val serverPlayer = mockk<ServerPlayer>()
        val player = mockk<CraftPlayer>()
        val sent = ArrayList<Packet<*>>()

        init {
            val uuid = UUID.randomUUID()
            val connection = mockk<ServerGamePacketListenerImpl>()
            every { connection.send(any()) } answers {
                sent.add(firstArg())
            }
            ServerPlayer::class.java.getField("connection").set(serverPlayer, connection)
            every { serverPlayer.uuid } returns uuid
            every { player.handle } returns serverPlayer
            every { player.uniqueId } returns uuid
        }

        /**
         * The packet that reaches the client when the server sends [packet].
         */
        fun receive(
            packet: ClientboundEntityPositionSyncPacket,
        ): ClientboundEntityPositionSyncPacket {
            val passedOn = packetHandlers.dispatch(
                direction = PacketDirection.CLIENTBOUND,
                packet = packet,
                serverPlayer = serverPlayer,
                player = player,
            )

            return assertIs(passedOn)
        }
    }

    private companion object {
        const val ENTITY_ID = 7
        val ENTITY_UUID: UUID = UUID.randomUUID()
    }
}
