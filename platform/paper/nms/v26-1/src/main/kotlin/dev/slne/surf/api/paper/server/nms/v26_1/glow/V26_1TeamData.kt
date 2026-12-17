package dev.slne.surf.api.paper.server.nms.v26_1.glow

import net.minecraft.ChatFormatting
import net.minecraft.world.scores.PlayerTeam
import net.minecraft.world.scores.Scoreboard
import net.minecraft.world.scores.Team
import java.util.*
import java.util.concurrent.ConcurrentHashMap

@Suppress("ClassName")
class V26_1TeamData(val teamId: String, color: ChatFormatting) {
    private val scoreboard = Scoreboard()
    val team = PlayerTeam(scoreboard, teamId).apply {
        collisionRule = Team.CollisionRule.NEVER
        this.color = color
    }

    private val seenBy = ConcurrentHashMap.newKeySet<UUID>()

    fun markSeen(uniqueId: UUID): Boolean = seenBy.add(uniqueId)
    fun isSeen(uniqueId: UUID): Boolean = seenBy.contains(uniqueId)
    fun removeSeen(uniqueId: UUID): Boolean = seenBy.remove(uniqueId)
}
