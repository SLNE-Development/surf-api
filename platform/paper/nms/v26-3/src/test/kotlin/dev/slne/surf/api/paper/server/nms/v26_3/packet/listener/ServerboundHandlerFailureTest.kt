package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketHandlerDiscovery
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.nms.listener.PacketEvent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.RenameItemPacket
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.rawPacketDirectionOf
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import net.minecraft.network.protocol.game.ServerboundRenameItemPacket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * A throwing serverbound handler drops the packet and ends the dispatch, for raw and for
 * wrapper handlers.
 */
@OptIn(NmsUseWithCaution::class)
class ServerboundHandlerFailureTest {

    private val owner = Any()
    private val keepAlive = ServerboundKeepAlivePacket(1L)
    private val renameItem = ServerboundRenameItemPacket("anvil")
    private val registry = PacketHandlerRegistry(V26_3PacketRegistry())
    private val discovery = PacketHandlerDiscovery(registry, ::rawPacketDirectionOf)

    class ThrowingRawHandler {
        @PacketHandler
        fun onKeepAlive(event: RawPacketEvent<ServerboundKeepAlivePacket>) {
            throw IllegalStateException("handler failed")
        }
    }

    class CountingRawHandler {
        var handled = 0

        @PacketHandler
        fun onKeepAlive(event: RawPacketEvent<ServerboundKeepAlivePacket>) {
            handled++
        }
    }

    class ThrowingWrapperHandler {
        @PacketHandler
        fun onRename(event: PacketEvent<RenameItemPacket>) {
            throw IllegalStateException("handler failed")
        }
    }

    class CountingWrapperHandler {
        var handled = 0

        @PacketHandler
        fun onRename(event: PacketEvent<RenameItemPacket>) {
            handled++
        }
    }

    @Test
    fun `a throwing raw handler drops the packet`() {
        discovery.register(owner, ThrowingRawHandler())

        assertNull(dispatch(keepAlive))
    }

    @Test
    fun `a throwing raw handler skips the handlers registered after it`() {
        val later = CountingRawHandler()
        discovery.register(owner, ThrowingRawHandler())
        discovery.register(owner, later)

        dispatch(keepAlive)

        assertEquals(0, later.handled)
    }

    @Test
    fun `control a raw handler that does not throw passes the packet on`() {
        val counting = CountingRawHandler()
        discovery.register(owner, counting)

        assertSame(keepAlive, dispatch(keepAlive))
        assertEquals(1, counting.handled)
    }

    @Test
    fun `a throwing wrapper handler drops the packet`() {
        discovery.register(owner, ThrowingWrapperHandler())

        assertNull(dispatch(renameItem))
    }

    @Test
    fun `a throwing wrapper handler skips the handlers registered after it`() {
        val later = CountingWrapperHandler()
        discovery.register(owner, ThrowingWrapperHandler())
        discovery.register(owner, later)

        dispatch(renameItem)

        assertEquals(0, later.handled)
    }

    @Test
    fun `control a wrapper handler that does not throw passes the packet on`() {
        val counting = CountingWrapperHandler()
        discovery.register(owner, counting)

        assertSame(renameItem, dispatch(renameItem))
        assertEquals(1, counting.handled)
    }

    private fun dispatch(packet: Any): Any? {
        return registry.dispatch(
            direction = PacketDirection.SERVERBOUND,
            packet = packet,
            serverPlayer = null,
            player = null,
        )
    }
}
