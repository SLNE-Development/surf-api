package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.AbstractChannelInjector.AbstractPacketHandler
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry
import io.mockk.mockk
import io.mockk.verify
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelPromise
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import org.bukkit.entity.Player
import kotlin.test.Test

/**
 * A failure of a packet handler cancels a serverbound packet and passes a clientbound one on.
 */
@OptIn(NmsUseWithCaution::class)
class PacketHandlerFailureTest {

    private val owner = Any()
    private val packet = ServerboundKeepAlivePacket(1L)
    private val context = mockk<ChannelHandlerContext>(relaxed = true)
    private val promise = mockk<ChannelPromise>()
    private val registry = PacketHandlerRegistry(V26_3PacketRegistry())
    private val handler = PlayerlessPacketHandler(registry)

    class PlayerlessPacketHandler(
        packetHandlers: PacketHandlerRegistry,
    ) : AbstractPacketHandler(packetHandlers) {
        override fun isPacket(msg: Any): Boolean = msg is Packet<*>
        override fun getPlayerFromConnection(): Any? = null
        override fun getBukkitPlayer(player: Any?): Player? = null
    }

    @Test
    fun `a failing serverbound handler cancels the packet`() {
        registerFailing(PacketDirection.SERVERBOUND)

        handler.channelRead(context, packet)

        verify(exactly = 0) { context.fireChannelRead(any()) }
    }

    @Test
    fun `a failing clientbound handler passes the packet on`() {
        registerFailing(PacketDirection.CLIENTBOUND)

        handler.write(context, packet, promise)

        verify(exactly = 1) { context.write(packet, promise) }
    }

    @Test
    fun `control a serverbound handler that does not fail passes the packet on`() {
        registry.registerRaw(
            owner = owner,
            direction = PacketDirection.SERVERBOUND,
            packetType = ServerboundKeepAlivePacket::class.java,
            priority = SurfEventPriority.NORMAL,
            ignoreCancelled = true,
            handler = {},
        )

        handler.channelRead(context, packet)

        verify(exactly = 1) { context.fireChannelRead(packet) }
    }

    private fun registerFailing(direction: PacketDirection) {
        registry.registerRaw(
            owner = owner,
            direction = direction,
            packetType = ServerboundKeepAlivePacket::class.java,
            priority = SurfEventPriority.NORMAL,
            ignoreCancelled = true,
            handler = { throw IllegalStateException("handler failed") },
        )
    }
}
