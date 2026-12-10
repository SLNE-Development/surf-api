package dev.slne.surf.api.paper.server.nms.v26_3.bridges

import dev.slne.surf.api.paper.api.nms.listener.NmsServerboundPacketListener
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.RenameItemPacket
import dev.slne.surf.api.paper.packet.listener.listener.PacketListener
import dev.slne.surf.api.paper.packet.listener.listener.PacketListenerResult
import dev.slne.surf.api.paper.packet.listener.listener.annotation.ServerboundListener
import io.mockk.every
import io.mockk.mockk
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import org.bukkit.entity.Player
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/**
 * A throwing serverbound listener cancels the packet, skips the listeners after it and is logged
 * once per listener and packet type.
 */
@OptIn(NmsUseWithCaution::class)
class ServerboundListenerFailureTest {

    private val keepAlive = ServerboundKeepAlivePacket(1L)
    private val failureLog = RecordingFailureLog()
    private val api = V26_3PacketListenerApiImpl(failureLog)
    private val bridge = V26_3SurfPaperNmsBridgeImpl(failureLog)

    class ThrowingAnnotatedListener : PacketListener {
        @ServerboundListener
        fun onKeepAlive(packet: ServerboundKeepAlivePacket): PacketListenerResult {
            throw IllegalStateException("listener failed")
        }
    }

    class CountingAnnotatedListener : PacketListener {
        var handled = 0

        @ServerboundListener
        fun onKeepAlive(packet: ServerboundKeepAlivePacket) {
            handled++
        }
    }

    class ThrowingNmsListener : NmsServerboundPacketListener<RenameItemPacket> {
        override fun handleServerboundPacket(
            packet: RenameItemPacket,
            player: Player,
        ): PacketListenerResult {
            throw IllegalStateException("listener failed")
        }
    }

    class CountingNmsListener : NmsServerboundPacketListener<RenameItemPacket> {
        var handled = 0

        override fun handleServerboundPacket(
            packet: RenameItemPacket,
            player: Player,
        ): PacketListenerResult {
            handled++

            return PacketListenerResult.CONTINUE
        }
    }

    @Test
    fun `a throwing annotated listener cancels the packet`() {
        api.registerListeners(ThrowingAnnotatedListener())

        assertNull(api.handleServerboundPacket(keepAlive, null))
    }

    @Test
    fun `a throwing annotated listener skips the listeners registered after it`() {
        val later = CountingAnnotatedListener()
        api.registerListeners(ThrowingAnnotatedListener())
        api.registerListeners(later)

        api.handleServerboundPacket(keepAlive, null)

        assertEquals(0, later.handled)
    }

    @Test
    fun `a throwing annotated listener is logged once for repeated packets`() {
        val listener = ThrowingAnnotatedListener()
        api.registerListeners(listener)

        repeat(3) { api.handleServerboundPacket(keepAlive, null) }

        val write = failureLog.writes.single()
        assertSame(listener, write.listener)
        assertEquals(ServerboundKeepAlivePacket::class.java, write.packetClass)
        assertEquals("listener failed", write.cause.message)
    }

    @Test
    fun `an annotated listener that is registered again is logged again`() {
        val listener = ThrowingAnnotatedListener()
        api.registerListeners(listener)
        api.handleServerboundPacket(keepAlive, null)
        api.unregisterListeners(listener)
        api.registerListeners(listener)

        api.handleServerboundPacket(keepAlive, null)

        assertEquals(2, failureLog.writes.size)
    }

    @Test
    fun `control annotated listeners that do not throw let the packet through`() {
        val counting = CountingAnnotatedListener()
        api.registerListeners(counting)

        assertSame(keepAlive, api.handleServerboundPacket(keepAlive, null))
        assertEquals(1, counting.handled)
        assertEquals(emptyList(), failureLog.writes)
    }

    @Test
    fun `a throwing nms listener cancels the packet`() {
        bridge.registerServerboundPacketListener(ThrowingNmsListener())

        assertNull(bridge.handleServerboundPacket(renameItemPacket(), mockk()))
    }

    @Test
    fun `a throwing nms listener skips the listeners registered after it`() {
        val later = CountingNmsListener()
        bridge.registerServerboundPacketListener(ThrowingNmsListener())
        bridge.registerServerboundPacketListener(later)

        bridge.handleServerboundPacket(renameItemPacket(), mockk())

        assertEquals(0, later.handled)
    }

    @Test
    fun `a throwing nms listener is logged once for repeated packets`() {
        val listener = ThrowingNmsListener()
        bridge.registerServerboundPacketListener(listener)
        val packet = renameItemPacket()

        repeat(3) { bridge.handleServerboundPacket(packet, mockk()) }

        val write = failureLog.writes.single()
        assertSame(listener, write.listener)
        assertEquals(RenameItemPacket::class.java, write.packetClass)
        assertEquals("listener failed", write.cause.message)
    }

    @Test
    fun `control nms listeners that do not throw let the packet through`() {
        val counting = CountingNmsListener()
        val packet = renameItemPacket()
        bridge.registerServerboundPacketListener(counting)

        assertSame(packet, bridge.handleServerboundPacket(packet, mockk()))
        assertEquals(1, counting.handled)
        assertEquals(emptyList(), failureLog.writes)
    }

    private fun renameItemPacket(): RenameItemPacket {
        val packet = mockk<RenameItemPacket>()
        every { packet.packetClass } returns RenameItemPacket::class.java

        return packet
    }
}
