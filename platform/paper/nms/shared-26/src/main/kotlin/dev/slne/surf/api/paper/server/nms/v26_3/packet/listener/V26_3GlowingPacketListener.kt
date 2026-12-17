package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.V26_3SurfPaperNmsGlowingBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_3.glow.V26_3SurfGlowingApiImpl
import dev.slne.surf.api.paper.server.nms.v26_3.glow.entity.V26_3EntityGlowingData
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.nmsPlayer
import dev.slne.surf.api.paper.server.nms.v26_3.reflection.V26_3NmsReflections
import glm_.or
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.syncher.SynchedEntityData.DataValue
import org.bukkit.entity.Player

/**
 * Keeps the glowing flag set in the entity data a viewer receives for an entity glowing for them.
 */
@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
@NmsComponent
class V26_3GlowingPacketListener(
    private val glowingApi: V26_3SurfGlowingApiImpl,
    private val glowingBridge: V26_3SurfPaperNmsGlowingBridgeImpl,
) {

    @PacketHandler
    fun onBundlePacket(event: RawPacketEvent<ClientboundBundlePacket>) {
        val player = event.nmsPlayer?.bukkitEntity ?: return

        val bundles = event.packet.subPackets().toMutableList()
        bundles.replaceAll { subPacket ->
            if (subPacket is ClientboundSetEntityDataPacket) {
                updatePacketIfNeeded(subPacket, player)
            } else {
                subPacket
            }
        }

        event.packet = ClientboundBundlePacket(bundles)
    }

    @PacketHandler
    fun onSetEntityDataPacket(event: RawPacketEvent<ClientboundSetEntityDataPacket>) {
        val player = event.nmsPlayer?.bukkitEntity ?: return

        event.packet = updatePacketIfNeeded(event.packet, player)
    }

    private fun updatePacketIfNeeded(
        packet: ClientboundSetEntityDataPacket,
        player: Player,
    ): ClientboundSetEntityDataPacket {
        if (glowingBridge.consumeIgnoredPacket(packet)) {
            return packet
        }

        val playerData = glowingApi.getEntityPlayerData(player) ?: return packet
        val glowingData = playerData.entities[packet.id] ?: return packet

        val incoming = packet.packedItems
        var flagsFound = false
        var edited = false
        val newItems = ArrayList<DataValue<*>>(incoming.size + 1)
        val dataFlagsShared = V26_3NmsReflections.getEntityDataFlagsSharedId()
        val dataFlagsSharedId = dataFlagsShared.id
        val glowingFlag = V26_3EntityGlowingData.glowingFlag

        for (dataValue in incoming) {
            if (dataValue.id == dataFlagsSharedId) {
                flagsFound = true
                val current = dataValue.value as Byte
                glowingData.otherFlags = current
                val withGlow: Byte = current or glowingFlag

                if (withGlow != current) {
                    edited = true
                    newItems.add(DataValue(dataFlagsSharedId, dataFlagsShared.serializer, withGlow))
                } else {
                    newItems.add(dataValue)
                }
            } else {
                newItems.add(dataValue)
            }
        }

        if (!edited && !flagsFound) {
            val withGlow = glowingData.otherFlags or glowingFlag

            if (withGlow != 0.toByte()) {
                edited = true
                newItems.add(DataValue(dataFlagsSharedId, dataFlagsShared.serializer, withGlow))
            }
        }

        return if (edited) ClientboundSetEntityDataPacket(packet.id, newItems) else packet
    }
}
