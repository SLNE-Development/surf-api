package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.event.SurfEventPriority
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.*
import dev.slne.surf.api.paper.nms.common.AbstractChannelInjector.AbstractPacketHandler
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelDuplexHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelPromise
import io.netty.channel.embedded.EmbeddedChannel
import net.kyori.adventure.key.Key
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import org.bukkit.entity.Player
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * The channel handler passes packets through the old-API listeners first and the packet handler
 * registry second. A dropped write completes its promise and releases the message, and a stopped
 * injector no longer dispatches.
 */
@OptIn(NmsUseWithCaution::class)
class PacketHandlerDispatchTest {

    private val owner = Any()
    private val registry = PacketHandlerRegistry(V26_3PacketRegistry())
    private val listenerApi = mockk<InternalPacketListenerApiBridge>()
    private val packetBridgeHandler = mockk<NmsPacketBridgeHandler> {
        every { wrapServerboundPacket(any()) } returns null
        every { wrapClientboundPacket(any()) } returns null
    }
    private val context = mockk<ChannelHandlerContext>(relaxed = true)
    private val promise = mockk<ChannelPromise>(relaxed = true)
    private val keepAlive = ServerboundKeepAlivePacket(1L)

    private inner class TestHandler(
        private val connectionPlayer: Any? = null,
    ) : AbstractPacketHandler(packetBridgeHandler, mockk(), listenerApi, registry) {
        override fun isPacket(msg: Any): Boolean = true
        override fun getPlayerFromConnection(): Any? = connectionPlayer
        override fun getBukkitPlayer(player: Any?): Player? = null
    }

    private inner class TestInjector : AbstractChannelInjector<TestHandler>() {
        override fun registerChannelInitializeListener(key: Key, listener: (Channel) -> Unit) {}
        override fun unregisterChannelInitializeListener(key: Key) {}
        override fun createPacketHandler(): TestHandler = TestHandler()
        override fun getNmsChannelHandlerName(): String = "packet_handler"

        fun inject(channel: Channel): TestHandler = getOrInjectPacketHandler(channel)
    }

    @Test
    fun `a packet handler that cancels a write completes the promise and releases the message`() {
        val message = Unpooled.buffer()
        cancelClientbound()
        every { listenerApi.handleClientboundPacket(any(), any()) } answers { firstArg() }

        TestHandler().write(context, message, promise)

        verify(exactly = 1) { promise.trySuccess() }
        verify(exactly = 0) { context.write(any(), any()) }
        assertEquals(0, message.refCnt())
    }

    @Test
    fun `an old listener that cancels a write completes the promise and releases the message`() {
        val message = Unpooled.buffer()
        every { listenerApi.handleClientboundPacket(any(), any()) } returns null

        TestHandler().write(context, message, promise)

        verify(exactly = 1) { promise.trySuccess() }
        assertEquals(0, message.refCnt())
    }

    @Test
    fun `an old listener that cancels a read keeps it from the registry and releases it`() {
        val message = Unpooled.buffer()
        var dispatched = 0
        registry.registerRaw(
            owner = owner,
            direction = PacketDirection.SERVERBOUND,
            packetType = ByteBuf::class.java,
            priority = SurfEventPriority.NORMAL,
            ignoreCancelled = false,
            handler = { dispatched++ },
        )
        every { listenerApi.handleServerboundPacket(any(), any()) } returns null

        TestHandler().channelRead(context, message)

        assertEquals(0, dispatched)
        assertEquals(0, message.refCnt())
        verify(exactly = 0) { context.fireChannelRead(any()) }
    }

    @Test
    fun `a packet handler runs on the packet the old listeners return`() {
        val received = ArrayList<Any>()
        registry.registerRaw(
            owner = owner,
            direction = PacketDirection.SERVERBOUND,
            packetType = ServerboundKeepAlivePacket::class.java,
            priority = SurfEventPriority.NORMAL,
            ignoreCancelled = false,
            handler = { received += it.packet },
        )
        every { listenerApi.handleServerboundPacket(any(), any()) } returns keepAlive

        TestHandler().channelRead(context, keepAlive)

        assertEquals(listOf<Any>(keepAlive), received)
        verify(exactly = 1) { context.fireChannelRead(keepAlive) }
    }

    @Test
    fun `a connection without an attached listener is not dispatched`() {
        var dispatched = 0
        registry.registerRaw(
            owner = owner,
            direction = PacketDirection.SERVERBOUND,
            packetType = ServerboundKeepAlivePacket::class.java,
            priority = SurfEventPriority.NORMAL,
            ignoreCancelled = false,
            handler = { dispatched++ },
        )

        TestHandler(AbstractPacketHandler.NO_CONNECTION_SENTINEL).channelRead(context, keepAlive)

        assertEquals(0, dispatched)
        verify(exactly = 1) { context.fireChannelRead(keepAlive) }
    }

    @Test
    fun `a stopped injector passes packets through and removes its handlers`() {
        val injector = TestInjector()
        val injected = newChannel()
        val handler = injector.inject(injected)

        assertNotNull(injected.pipeline().get("surf_api_packet_listener"))

        injector.unregister()

        assertNull(injected.pipeline().get("surf_api_packet_listener"))

        handler.channelRead(context, keepAlive)

        verify(exactly = 1) { context.fireChannelRead(keepAlive) }

        val late = newChannel()
        injector.inject(late)

        assertNull(late.pipeline().get("surf_api_packet_listener"))
    }

    private fun newChannel(): EmbeddedChannel {
        val channel = EmbeddedChannel()

        channel.pipeline().addLast("packet_handler", ChannelDuplexHandler())

        return channel
    }

    private fun cancelClientbound() {
        registry.registerRaw(
            owner = owner,
            direction = PacketDirection.CLIENTBOUND,
            packetType = ByteBuf::class.java,
            priority = SurfEventPriority.NORMAL,
            ignoreCancelled = false,
            handler = { it.isCancelled = true },
        )
    }
}
