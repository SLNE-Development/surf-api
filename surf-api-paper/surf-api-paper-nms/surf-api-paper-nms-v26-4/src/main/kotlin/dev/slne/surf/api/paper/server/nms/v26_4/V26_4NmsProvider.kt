package dev.slne.surf.api.paper.server.nms.v26_4

import dev.slne.surf.api.paper.glow.SurfGlowingApi
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.*
import dev.slne.surf.api.paper.nms.bridges.packets.SurfPaperNmsPacketBridges
import dev.slne.surf.api.paper.nms.bridges.packets.block.SurfPaperNmsBlockPackets
import dev.slne.surf.api.paper.nms.bridges.packets.entity.SurfPaperNmsSpawnPackets
import dev.slne.surf.api.paper.nms.bridges.packets.player.SurfPaperNmsPlayerChatPackets
import dev.slne.surf.api.paper.nms.bridges.packets.player.SurfPaperNmsPlayerPackets
import dev.slne.surf.api.paper.nms.bridges.packets.player.SurfPaperNmsPlayerToastPackets
import dev.slne.surf.api.paper.nms.common.*
import dev.slne.surf.api.paper.nms.common.scoreboard.PlayerNmsScoreboard
import dev.slne.surf.api.paper.packet.listener.listener.PacketListener
import dev.slne.surf.api.paper.region.TickThreadGuard
import dev.slne.surf.api.paper.server.nms.v26_4.bridges.*
import dev.slne.surf.api.paper.server.nms.v26_4.bridges.packets.V26_4SurfPaperNmsPacketBridgesImpl
import dev.slne.surf.api.paper.server.nms.v26_4.bridges.packets.block.V26_4SurfPaperNmsBlockPacketsImpl
import dev.slne.surf.api.paper.server.nms.v26_4.bridges.packets.entity.V26_4SurfPaperNmsSpawnPacketsImpl
import dev.slne.surf.api.paper.server.nms.v26_4.bridges.packets.player.V26_4SurfPaperNmsPlayerChatPacketsImpl
import dev.slne.surf.api.paper.server.nms.v26_4.bridges.packets.player.V26_4SurfPaperNmsPlayerPacketsImpl
import dev.slne.surf.api.paper.server.nms.v26_4.bridges.packets.player.V26_4SurfPaperNmsPlayerToastPacketsImpl
import dev.slne.surf.api.paper.server.nms.v26_4.glow.V26_4GlowingLifecycleHandler
import dev.slne.surf.api.paper.server.nms.v26_4.glow.V26_4SurfGlowingApiImpl
import dev.slne.surf.api.paper.server.nms.v26_4.packet.listener.V26_4ChannelInjector
import dev.slne.surf.api.paper.server.nms.v26_4.packet.listener.V26_4CommandSendPacketBlockerListenerImpl
import dev.slne.surf.api.paper.server.nms.v26_4.packet.listener.V26_4GlowingPacketListener
import dev.slne.surf.api.paper.server.nms.v26_4.packet.lore.V26_4PacketLoreListener
import dev.slne.surf.api.paper.server.nms.v26_4.packet.lore.V26_4PacketLoreRegistry
import dev.slne.surf.api.paper.server.nms.v26_4.reflection.V26_4Reflection
import dev.slne.surf.api.paper.server.nms.v26_4.region.V26_4TickThreadGuard
import dev.slne.surf.api.paper.server.nms.v26_4.scoreboard.V26_4PlayerNmsScoreboardImpl
import dev.slne.surf.api.shared.internal.nms.NmsProviderMarker
import dev.slne.surf.api.shared.internal.nms.NmsVersion
import org.bukkit.entity.Player
import org.bukkit.plugin.java.JavaPlugin
import java.util.*

@Suppress("ClassName")
@OptIn(NmsUseWithCaution::class)
@NmsProviderMarker(NmsVersion.V26_4)
class V26_4NmsProvider(override val plugin: JavaPlugin) : NmsProvider {
    override val version: NmsVersion = NmsVersion.V26_4

    override fun createNmsBridge() = V26_4SurfPaperNmsBridgeImpl()
    override fun createCommonBridge(): SurfPaperNmsCommonBridge =
        V26_4SurfPaperNmsCommonBridgeImpl()

    override fun createEntityBridge(): SurfPaperNmsEntityBridge = V26_4SurfPaperNmsEntityBridgeImpl()
    override fun createPortalBridge(): SurfPaperNmsPortalBridge = V26_4SurfPaperNmsPortalBridgeImpl()
    override fun createPlayerBridge(): SurfPaperNmsPlayerBridge = V26_4SurfPaperNmsPlayerBridgeImpl()
    override fun createItemBridge(): SurfPaperNmsItemBridge = V26_4SurfPaperNmsItemBridgeImpl()
    override fun createNbtBridge(): SurfPaperNmsNbtBridge = V26_4SurfPaperNmsNbtBridgeImpl()
    override fun createGlowingBridge(): SurfPaperNmsGlowingBridge = V26_4SurfPaperNmsGlowingBridgeImpl
    override fun createStatsBridge(): SurfPaperNmsStatsBridge = V26_4SurfPaperNmsStatsBridgeImpl()
    override fun createLootTableBridge(): SurfPaperNmsLootTableBridge = V26_4SurfPaperNmsLootTableBridgeImpl()
    override fun createCommandArgumentTypesBridge(): SurfPaperNmsCommandArgumentTypesBridge =
        V26_4SurfPaperNmsCommandArgumentTypesBridgeImpl()

    override fun createPacketBridges(): SurfPaperNmsPacketBridges = V26_4SurfPaperNmsPacketBridgesImpl()

    override fun createBlockPackets(): SurfPaperNmsBlockPackets = V26_4SurfPaperNmsBlockPacketsImpl()
    override fun createSpawnPackets(): SurfPaperNmsSpawnPackets = V26_4SurfPaperNmsSpawnPacketsImpl()
    override fun createPlayerPackets(): SurfPaperNmsPlayerPackets = V26_4SurfPaperNmsPlayerPacketsImpl()
    override fun createPlayerChatPackets(): SurfPaperNmsPlayerChatPackets = V26_4SurfPaperNmsPlayerChatPacketsImpl()
    override fun createPlayerToastPackets(): SurfPaperNmsPlayerToastPackets = V26_4SurfPaperNmsPlayerToastPacketsImpl()

    override fun createTickThreadGuard(): TickThreadGuard = V26_4TickThreadGuard()
    override fun getLibLoaderBridge(): LibLoaderBridge = V26_4LibLoaderBridgeImpl
    override fun getPacketBridgeHandler(): NmsPacketBridgeHandler = V26_4NmsPacketBridgeHandler
    override fun createPacketLoreRegistry(): PacketLoreRegistry = V26_4PacketLoreRegistry()
    override fun createGlowingLifecycleHandler(): GlowingLifecycleHandler = V26_4GlowingLifecycleHandler()
    override fun createGlowingApi(): SurfGlowingApi = V26_4SurfGlowingApiImpl
    override fun createPlayerScoreboard(player: Player): PlayerNmsScoreboard = V26_4PlayerNmsScoreboardImpl(player)
    override fun createChannelInjector(): AbstractChannelInjector<*> = V26_4ChannelInjector
    override fun createPacketListenerApi(): InternalPacketListenerApiBridge = V26_4PacketListenerApiImpl()

    override fun createCommandSendPacketBlockerListener(blockedPlayers: Set<UUID>): CommandSendPacketBlockerListener {
        return V26_4CommandSendPacketBlockerListenerImpl(blockedPlayers)
    }

    override fun createPacketListeners(): List<PacketListener> = listOf(
        V26_4PacketLoreListener,
        V26_4GlowingPacketListener,
    )

    override fun initialize() {
        V26_4Reflection.initialize()
        V26_4SurfPaperNmsItemBridgeImpl.CreativeOrderComparator.init()
    }

    override fun shutdown() {
        // No cleanup needed
    }
}
