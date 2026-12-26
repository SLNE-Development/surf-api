package dev.slne.surf.api.paper.server.nms.v26_3.packet.listener

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.NmsComponent
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.RawPacketEvent
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.V26_3SurfPaperNmsGlowingBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_3.glow.V26_3SurfGlowingApiImpl
import dev.slne.surf.api.paper.server.nms.v26_3.glow.V26_3TeamRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.glow.entity.V26_3EntityGlowingData
import dev.slne.surf.api.paper.server.nms.v26_3.listener.packets.nmsPlayer
import dev.slne.surf.api.paper.server.nms.v26_3.reflection.V26_3NmsReflections
import glm_.or
import net.minecraft.network.protocol.game.ClientboundBundlePacket
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket
import net.minecraft.network.syncher.SynchedEntityData.DataValue
import org.bukkit.entity.Player

/**
 * Keeps the glowing flag set in the entity data a viewer receives for an entity glowing for them.
 *
 * It also drops the removal of an entry that the named glow team no longer holds on the viewer's
 * client, because the client disconnects on such a removal. Other teams take entries over, for
 * example when a nametag plugin adds a glowing player to its own team, so the decision is made in
 * the order in which the team packets reach the client.
 */
@OptIn(NmsUseWithCaution::class)
@Suppress("ClassName")
@NmsComponent
class V26_3GlowingPacketListener(
    private val glowingApi: V26_3SurfGlowingApiImpl,
    private val glowingBridge: V26_3SurfPaperNmsGlowingBridgeImpl,
    private val teamRegistry: V26_3TeamRegistry,
) {

    @PacketHandler
    fun onBundlePacket(event: RawPacketEvent<ClientboundBundlePacket>) {
        val player = event.nmsPlayer?.bukkitEntity ?: return

        val bundles = event.packet.subPackets().toMutableList()
        bundles.removeAll { subPacket ->
            subPacket is ClientboundSetPlayerTeamPacket && !trackTeamPacket(subPacket, player)
        }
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
    fun onSetPlayerTeamPacket(event: RawPacketEvent<ClientboundSetPlayerTeamPacket>) {
        val player = event.nmsPlayer?.bukkitEntity ?: return

        if (!trackTeamPacket(event.packet, player)) {
            event.isCancelled = true
        }
    }

    @PacketHandler
    fun onSetEntityDataPacket(event: RawPacketEvent<ClientboundSetEntityDataPacket>) {
        val player = event.nmsPlayer?.bukkitEntity ?: return

        event.packet = updatePacketIfNeeded(event.packet, player)
    }

    /**
     * Records how [packet] changes the glow teams on the client of [player].
     *
     * @return `false` if [packet] removes an entry from a glow team that does not hold it on the
     *   client
     */
    private fun trackTeamPacket(packet: ClientboundSetPlayerTeamPacket, player: Player): Boolean {
        val clientTeams = glowingApi.getEntityPlayerData(player)?.clientTeamsByEntry ?: return true
        val teamName = packet.name
        val isGlowTeam = teamRegistry.isGlowTeam(teamName)

        when (packet.playerAction) {
            ClientboundSetPlayerTeamPacket.Action.ADD -> for (entry in packet.players) {
                if (isGlowTeam) {
                    clientTeams[entry] = teamName
                } else {
                    clientTeams.remove(entry)
                }
            }

            ClientboundSetPlayerTeamPacket.Action.REMOVE -> if (isGlowTeam) {
                return packet.players.all { entry -> clientTeams.remove(entry, teamName) }
            }

            null -> Unit
        }

        return true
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
