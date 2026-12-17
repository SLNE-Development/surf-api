package dev.slne.surf.api.paper.server.nms.v26_3.listener.packets

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.DisconnectPacket
import dev.slne.surf.api.paper.nms.listener.packets.clientbound.SystemChatPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.CommandSuggestionPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.RenameItemPacket
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.SignUpdatePacket
import io.mockk.mockk
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket
import net.minecraft.network.protocol.common.custom.BrandPayload
import net.minecraft.network.protocol.game.*
import kotlin.test.*
import dev.slne.surf.api.paper.nms.listener.packets.serverbound.ServerboundCustomPayloadPacket as ApiServerboundCustomPayloadPacket

/**
 * The registry maps a packet class to the wrapper type without creating a wrapper, and applies the
 * per-instance acceptance of a custom payload only when it wraps.
 */
@OptIn(NmsUseWithCaution::class)
class V26_3PacketRegistryTest {

    private val registry = V26_3PacketRegistry()

    @Test
    fun `every wrapped serverbound class maps to its wrapper type`() {
        val expected = mapOf(
            ServerboundSignUpdatePacket::class.java to SignUpdatePacket::class.java,
            ServerboundRenameItemPacket::class.java to RenameItemPacket::class.java,
            ServerboundCommandSuggestionPacket::class.java to
                CommandSuggestionPacket::class.java,
            ServerboundCustomPayloadPacket::class.java to
                ApiServerboundCustomPayloadPacket::class.java,
        )

        for ((packetClass, wrapperType) in expected) {
            assertEquals(wrapperType, serverboundType(packetClass))
        }
    }

    @Test
    fun `every wrapped clientbound class maps to its wrapper type`() {
        val disconnect = clientboundType(ClientboundDisconnectPacket::class.java)
        val systemChat = clientboundType(ClientboundSystemChatPacket::class.java)

        assertEquals(DisconnectPacket::class.java, disconnect)
        assertEquals(SystemChatPacket::class.java, systemChat)
    }

    @Test
    fun `a class without a wrapper and a class of the other direction have no wrapper type`() {
        assertNull(serverboundType(ServerboundKeepAlivePacket::class.java))
        assertNull(serverboundType(ClientboundSystemChatPacket::class.java))
        assertNull(clientboundType(ServerboundRenameItemPacket::class.java))
    }

    @Test
    fun `wrapping and unwrapping returns the same raw packet`() {
        val packet = ServerboundRenameItemPacket("anvil")

        val wrapper = registry.wrap(PacketDirection.SERVERBOUND, packet)

        assertNotNull(wrapper)
        assertSame(packet, registry.unwrap(wrapper))
    }

    @Test
    fun `a packet without a wrapper is not wrapped`() {
        assertNull(registry.wrap(PacketDirection.SERVERBOUND, ServerboundKeepAlivePacket(1L)))
    }

    @Test
    fun `a custom payload of an accepted type is wrapped`() {
        val packet = ServerboundCustomPayloadPacket(BrandPayload("vanilla"))

        assertNotNull(registry.wrap(PacketDirection.SERVERBOUND, packet))
    }

    @Test
    fun `a custom payload of another type is not wrapped but keeps its wrapper type`() {
        val packet = ServerboundCustomPayloadPacket(mockk())

        assertNull(registry.wrap(PacketDirection.SERVERBOUND, packet))
        assertEquals(
            ApiServerboundCustomPayloadPacket::class.java,
            serverboundType(packet.javaClass),
        )
    }

    @Test
    fun `the direction of a raw packet comes from the listener it is bound to`() {
        val serverbound = rawPacketDirectionOf(ServerboundKeepAlivePacket::class.java)
        val clientbound = rawPacketDirectionOf(ClientboundKeepAlivePacket::class.java)

        assertEquals(PacketDirection.SERVERBOUND, serverbound)
        assertEquals(PacketDirection.CLIENTBOUND, clientbound)
    }

    @Test
    fun `the direction is resolved through a generic superclass`() {
        val direction = rawPacketDirectionOf(ClientboundBundlePacket::class.java)

        assertEquals(PacketDirection.CLIENTBOUND, direction)
    }

    @Test
    fun `the direction of an unbound type is null`() {
        assertNull(rawPacketDirectionOf(Packet::class.java))
        assertNull(rawPacketDirectionOf(Any::class.java))
    }

    private fun serverboundType(packetClass: Class<*>): Class<*>? {
        return registry.wrapperType(PacketDirection.SERVERBOUND, packetClass)
    }

    private fun clientboundType(packetClass: Class<*>): Class<*>? {
        return registry.wrapperType(PacketDirection.CLIENTBOUND, packetClass)
    }
}
