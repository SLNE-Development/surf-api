package dev.slne.surf.api.paper.server.nms.v26_3.glow.entity

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.packets.PacketOperation
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.V26_3SurfPaperNmsGlowingBridgeImpl
import dev.slne.surf.api.paper.server.nms.v26_3.bridges.packets.V26_3PacketOperationImpl
import dev.slne.surf.api.paper.server.nms.v26_3.glow.V26_3TeamRegistry
import dev.slne.surf.api.paper.server.nms.v26_3.reflection.V26_3NmsReflections
import glm_.and
import glm_.or
import net.minecraft.world.scores.TeamColor

@NmsUseWithCaution
@Suppress("ClassName")
class V26_3EntityGlowingData(
    val playerData: EntityPlayerData,
    val entityId: Int,
    val teamId: String,
    var color: TeamColor?,
    var otherFlags: Byte,
    private val glowingBridge: V26_3SurfPaperNmsGlowingBridgeImpl,
    private val teamRegistry: V26_3TeamRegistry,
) {

    fun sendTeamColor(): PacketOperation {
        val color = color ?: return V26_3PacketOperationImpl.empty()

        val teamData = teamRegistry.getByColor(color)

        val operation = PacketOperation.start()

        if (teamData.markSeen(playerData.uuid)) {
            operation.add(glowingBridge.createTeam(teamData))
        }

        operation.add(glowingBridge.addEntityToTeam(teamData, teamId))
        playerData.recordsByEntry[teamId] = this

        return operation
    }

    fun removeFromTeam(): PacketOperation {
        val color = color ?: return V26_3PacketOperationImpl.empty()

        val teamData = teamRegistry.getByColorOrNull(color)
            ?: return V26_3PacketOperationImpl.empty()

        val operation = PacketOperation.start()

        if (playerData.recordsByEntry.remove(teamId, this)) {
            operation.add(glowingBridge.removeEntityFromTeam(teamData, teamId))
        }

        return operation
    }

    fun sendGlowingFlag(enabled: Boolean, ignorePacket: Boolean = false): PacketOperation {
        val newFlags = if (enabled) {
            otherFlags or glowingFlag
        } else {
            otherFlags and glowingFlag.inv()
        }

        return glowingBridge.setEntityFlags(entityId, newFlags, ignorePacket)
    }

    fun computeFlags(): Byte {
        return (otherFlags and glowingFlag.inv()).or(if (color != null) glowingFlag else 0)
    }

    companion object {
        /**
         * The bit of the glowing flag in an entity's shared flags.
         */
        val glowingFlag = 1 shl V26_3NmsReflections.getEntityFlagGlowing()
    }
}
