@file:Suppress("UnstableApiUsage")

package dev.slne.surf.api.paper.nms.bridges.packets.player

import com.destroystokyo.paper.profile.PlayerProfile
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.data.chat.RemoteChatSessionData
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.spring.SurfApiBean
import io.papermc.paper.math.BlockPosition
import net.kyori.adventure.text.Component
import org.bukkit.GameMode
import org.bukkit.block.sign.Side
import org.bukkit.event.inventory.InventoryType
import org.bukkit.inventory.ItemStack
import org.jetbrains.annotations.ApiStatus
import java.util.*

@NmsUseWithCaution
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfPaperNmsPlayerPackets {
    fun openSignEditor(position: BlockPosition, side: Side): PacketOperation

    fun openInventory(syncId: Int, type: InventoryType, title: Component): PacketOperation

    fun setInventorySlot(syncId: Int, revision: Int, slot: Int, item: ItemStack): PacketOperation

    fun closeInventory(syncId: Int): PacketOperation

    fun createNewPlayerInfoUpdate(
        profileId: UUID,
        profile: PlayerProfile,
        listed: Boolean,
        latency: Int,
        gameMode: GameMode,
        displayName: Component?,
        showHat: Boolean,
        listOrder: Int,
        chatSession: RemoteChatSessionData?,
    ): PacketOperation

    fun removePlayerInfoUpdate(profileIds: List<UUID>): PacketOperation
}
