package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.AbstractChannelInjector.AbstractPacketHandler
import dev.slne.surf.api.paper.nms.common.InternalNmsBridge
import dev.slne.surf.api.paper.nms.common.InternalPacketListenerApiBridge
import dev.slne.surf.api.paper.nms.common.NmsPacketBridgeHandler
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelPromise
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import org.bukkit.entity.Player
import kotlin.test.Test

/**
 * A failure of the packet listeners cancels a serverbound packet and passes a clientbound one on.
 */
@OptIn(NmsUseWithCaution::class)
class PacketHandlerFailureTest {

    private val packet = ServerboundKeepAlivePacket(1L)
    private val context = mockk<ChannelHandlerContext>(relaxed = true)
    private val promise = mockk<ChannelPromise>()
    private val listenerApi = mockk<InternalPacketListenerApiBridge>()
    private val packetBridgeHandler = mockk<NmsPacketBridgeHandler> {
        every { wrapServerboundPacket(any()) } returns null
        every { wrapClientboundPacket(any()) } returns null
    }
    private val handler = PlayerlessPacketHandler(
        packetBridgeHandler,
        mockk(),
        listenerApi,
        PacketHandlerRegistry(V26_3PacketRegistry()),
    )

    class PlayerlessPacketHandler(
        packetBridgeHandler: NmsPacketBridgeHandler,
        bridge: InternalNmsBridge,
        packetListenerApi: InternalPacketListenerApiBridge,
        packetHandlers: PacketHandlerRegistry,
    ) : AbstractPacketHandler(packetBridgeHandler, bridge, packetListenerApi, packetHandlers) {
        override fun isPacket(msg: Any): Boolean = msg is Packet<*>
        override fun getPlayerFromConnection(): Any? = null
        override fun getBukkitPlayer(player: Any?): Player? = null
    }

    @Test
    fun `a failing serverbound handler cancels the packet`() {
        every { listenerApi.handleServerboundPacket(any(), any()) } throws
            IllegalStateException("handler failed")

        handler.channelRead(context, packet)

        verify(exactly = 0) { context.fireChannelRead(any()) }
    }

    @Test
    fun `a failing clientbound handler passes the packet on`() {
        every { listenerApi.handleClientboundPacket(any(), any()) } throws
            IllegalStateException("handler failed")

        handler.write(context, packet, promise)

        verify(exactly = 1) { context.write(packet, promise) }
    }

    @Test
    fun `control a serverbound handler that does not fail passes the packet on`() {
        every { listenerApi.handleServerboundPacket(any(), any()) } returns packet

        handler.channelRead(context, packet)

        verify(exactly = 1) { context.fireChannelRead(packet) }
    }
}
