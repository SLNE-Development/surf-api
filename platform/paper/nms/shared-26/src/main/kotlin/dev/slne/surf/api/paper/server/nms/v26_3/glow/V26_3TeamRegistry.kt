package dev.slne.surf.api.paper.server.nms.v26_3.glow

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.NmsComponent
import net.minecraft.world.scores.TeamColor
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Holds the glow team of each [TeamColor].
 *
 * Teams are created on first use and kept for the lifetime of the registry. All methods are safe to
 * call from any thread.
 */
@NmsUseWithCaution
@Suppress("ClassName")
@NmsComponent
class V26_3TeamRegistry {
    private val teams = ConcurrentHashMap<TeamColor, V26_3TeamData>()
    private val nextTeamNumber = AtomicInteger()

    fun getByColor(color: TeamColor): V26_3TeamData {
        return teams.computeIfAbsent(color) {
            V26_3TeamData("glow-${nextTeamNumber.getAndIncrement()}-${color.ordinal}", color)
        }
    }

    fun isGlowTeam(teamName: String): Boolean = teams.values.any { it.teamId == teamName }

    fun getByColorOrNull(color: TeamColor): V26_3TeamData? = teams[color]

    fun removeFromAll(viewerUuid: UUID) {
        for (team in teams.values) {
            team.removeSeen(viewerUuid)
        }
    }
}
