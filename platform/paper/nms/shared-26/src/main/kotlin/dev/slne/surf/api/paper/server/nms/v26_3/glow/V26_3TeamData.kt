package dev.slne.surf.api.paper.server.nms.v26_3.glow

import net.minecraft.world.scores.PlayerTeam
import net.minecraft.world.scores.Scoreboard
import net.minecraft.world.scores.Team
import net.minecraft.world.scores.TeamColor
import java.util.*
import java.util.concurrent.ConcurrentHashMap

@Suppress("ClassName")
class V26_3TeamData(val teamId: String, color: TeamColor) {
    private val scoreboard = Scoreboard()
    val team = PlayerTeam(scoreboard, teamId).apply {
        collisionRule = Team.CollisionRule.NEVER
        this.color = Optional.of(color)
    }

    private val seenBy = ConcurrentHashMap.newKeySet<UUID>()

    fun markSeen(uniqueId: UUID): Boolean = seenBy.add(uniqueId)
    fun isSeen(uniqueId: UUID): Boolean = seenBy.contains(uniqueId)
    fun removeSeen(uniqueId: UUID): Boolean = seenBy.remove(uniqueId)
}
