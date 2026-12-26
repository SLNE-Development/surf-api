package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.PacketDirection
import dev.slne.surf.api.paper.nms.common.PacketHandlerDiscovery
import dev.slne.surf.api.paper.nms.common.PacketHandlerRegistry
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.V26_3SurfPaperNmsGlowingBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_3.glow.V26_3SurfGlowingApiImpl
import dev.slne.surf.api.paper.server.nms.v26_3.glow.V26_3TeamRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.V26_3PacketRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.rawPacketDirectionOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.server.level.ServerPlayer
import org.bukkit.craftbukkit.entity.CraftPlayer
import kotlin.test.Test
import kotlin.test.assertSame

/**
 * The raw `@PacketHandler` methods of the glowing listener are discovered and dispatched, and they
 * return without touching the packet while the connection has no player.
 */
@OptIn(NmsUseWithCaution::class)
class GlowingPacketHandlerTest {

    private val owner = Any()
    private val registry = PacketHandlerRegistry(V26_3PacketRegistry())
    private val discovery = PacketHandlerDiscovery(registry, ::rawPacketDirectionOf)
    private val glowingApi = mockk<V26_3SurfGlowingApiImpl>()
    private val glowingBridge = mockk<V26_3SurfPaperNmsGlowingBridgeImpl>()
    private val teamRegistry = mockk<V26_3TeamRegistry>()
    private val glowing = V26_3GlowingPacketListener(glowingApi, glowingBridge, teamRegistry)

    @Test
    fun `a discovered glowing handler runs for a connection with a player`() {
        val player = mockk<CraftPlayer>()
        val serverPlayer = mockk<ServerPlayer>()
        val packet = ClientboundSetEntityDataPacket(1, emptyList())
        every { serverPlayer.bukkitEntity } returns player
        every { glowingBridge.consumeIgnoredPacket(packet) } returns false
        every { glowingApi.getEntityPlayerData(player) } returns null
        discovery.register(owner, glowing)

        val result = registry.dispatch(
            direction = PacketDirection.CLIENTBOUND,
            packet = packet,
            serverPlayer = serverPlayer,
            player = player,
        )

        assertSame(packet, result)
        verify(exactly = 1) { glowingApi.getEntityPlayerData(player) }
    }

    @Test
    fun `the entity data handler leaves a connection without a player alone`() {
        val event = mockk<RawPacketEvent<ClientboundSetEntityDataPacket>>()
        every { event.serverPlayer } returns null

        glowing.onSetEntityDataPacket(event)

        verify(exactly = 1) { event.serverPlayer }
        verify(exactly = 0) { glowingBridge.consumeIgnoredPacket(any()) }
    }

    @Test
    fun `the bundle handler leaves a connection without a player alone`() {
        val event = mockk<RawPacketEvent<ClientboundBundlePacket>>()
        every { event.serverPlayer } returns null

        glowing.onBundlePacket(event)

        verify(exactly = 1) { event.serverPlayer }
        verify(exactly = 0) { glowingBridge.consumeIgnoredPacket(any()) }
    }
}
