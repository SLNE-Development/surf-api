package dev.slne.surf.api.paper.server.nms.v26_1.glow

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.NmsComponent
import net.minecraft.ChatFormatting
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Holds the glow team of each [ChatFormatting] color.
 *
 * Teams are created on first use and kept for the lifetime of the registry. All methods are safe to
 * call from any thread.
 */
@NmsUseWithCaution
@Suppress("ClassName")
@NmsComponent
class V26_1TeamRegistry {
    private val teams = ConcurrentHashMap<ChatFormatting, V26_1TeamData>()
    private val nextTeamNumber = AtomicInteger()

    fun getByColor(color: ChatFormatting): V26_1TeamData {
        return teams.computeIfAbsent(color) {
            V26_1TeamData("glow-${nextTeamNumber.getAndIncrement()}${color.char}", color)
        }
    }

    fun isGlowTeam(teamName: String): Boolean = teams.values.any { it.teamId == teamName }

    fun getByColorOrNull(color: ChatFormatting): V26_1TeamData? = teams[color]

    fun removeFromAll(viewerUuid: UUID) {
        for (team in teams.values) {
            team.removeSeen(viewerUuid)
        }
    }
}
