package dev.slne.surf.api.paper.server.nms.v26_3.bridges.packets

import dev.slne.surf.api.paper.server.nms.v26_3.bridges.allocate
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.setField
import io.mockk.every
import io.mockk.mockk
import net.minecraft.SharedConstants
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundPingPacket
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.server.Bootstrap
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.ServerGamePacketListenerImpl
import org.bukkit.craftbukkit.entity.CraftPlayer
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * FR-0060: `PacketOperation.execute` must not send a bundle the vanilla client rejects.
 */
class FR0060ReproTest {

    private val sentPackets = ArrayList<Packet<*>>()

    @BeforeTest
    fun bootstrapMinecraftRegistries() {
        SharedConstants.tryDetectVersion()
        Bootstrap.bootStrap()
    }

    @Test
    fun `an operation with more packets than the client bundle limit is split`() {
        val player = playerCapturingPackets()
        val operation = V26_3PacketOperationImpl.multi { _, packets ->
            repeat(OPERATION_SIZE) { index -> packets.add(ClientboundPingPacket(index)) }
        }

        operation.execute(player)

        val largestBundle = sentPackets
            .filterIsInstance<ClientboundBundlePacket>()
            .maxOfOrNull { bundle -> bundle.subPackets().count() }
            ?: 0

        assertTrue(
            largestBundle <= CLIENT_BUNDLE_SIZE_LIMIT,
            "every bundle must hold at most $CLIENT_BUNDLE_SIZE_LIMIT packets, " +
                "but one held $largestBundle",
        )
    }

    @Test
    fun `control an operation below the limit is sent as one bundle`() {
        val player = playerCapturingPackets()
        val operation = V26_3PacketOperationImpl.multi { _, packets ->
            repeat(SMALL_OPERATION_SIZE) { index -> packets.add(ClientboundPingPacket(index)) }
        }

        operation.execute(player)

        val bundle = sentPackets.single() as ClientboundBundlePacket
        assertEquals(SMALL_OPERATION_SIZE, bundle.subPackets().count())
    }

    @Test
    fun `a split operation delivers every packet in its original order`() {
        val player = playerCapturingPackets()
        val operation = V26_3PacketOperationImpl.multi { _, packets ->
            repeat(OPERATION_SIZE) { index -> packets.add(ClientboundPingPacket(index)) }
        }

        operation.execute(player)

        val deliveredIds = sentPackets
            .filterIsInstance<ClientboundBundlePacket>()
            .flatMap { bundle -> bundle.subPackets() }
            .map { packet -> (packet as ClientboundPingPacket).id }

        assertEquals((0 until OPERATION_SIZE).toList(), deliveredIds)
    }

    @Test
    fun `a trailing single packet of a split operation is sent without a bundle`() {
        val player = playerCapturingPackets()
        val operation = V26_3PacketOperationImpl.multi { _, packets ->
            repeat(CLIENT_BUNDLE_SIZE_LIMIT + 1) { index ->
                packets.add(ClientboundPingPacket(index))
            }
        }

        operation.execute(player)

        assertEquals(2, sentPackets.size)
        val fullBundle = sentPackets[0] as ClientboundBundlePacket
        val trailingPacket = sentPackets[1] as ClientboundPingPacket
        assertEquals(CLIENT_BUNDLE_SIZE_LIMIT, fullBundle.subPackets().count())
        assertEquals(CLIENT_BUNDLE_SIZE_LIMIT, trailingPacket.id)
    }

    private fun playerCapturingPackets(): CraftPlayer {
        val connection = mockk<ServerGamePacketListenerImpl>()
        every { connection.send(any()) } answers { sentPackets.add(firstArg()) }

        val nmsPlayer = allocate<ServerPlayer>()
        setField(nmsPlayer, "connection", connection)

        val player = allocate<CraftPlayer>()
        setField(player, "entity", nmsPlayer)

        return player
    }

    private companion object {
        /**
         * `BundlerInfo.BUNDLE_SIZE_LIMIT`, above which the client's bundle decoder throws.
         */
        const val CLIENT_BUNDLE_SIZE_LIMIT = 4096
        const val OPERATION_SIZE = 5000
        const val SMALL_OPERATION_SIZE = 10
    }
}
