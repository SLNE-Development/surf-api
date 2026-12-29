package dev.slne.surf.api.paper.server.impl.npc

import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.bridges.SurfPaperNmsViewerRotationBridge
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import kotlin.math.roundToInt

/**
 * Records the rotations that viewers were sent and the ones that are still kept for them.
 *
 * Angles are rounded to whole degrees.
 */
@OptIn(NmsUseWithCaution::class)
internal class FakeViewerRotationBridge : SurfPaperNmsViewerRotationBridge {
    val sent = ArrayList<SentRotation>()
    val kept = HashMap<Player, SentRotation>()

    override fun setViewerRotation(entity: Entity, viewer: Player, yaw: Float, pitch: Float) {
        val rotation = SentRotation(viewer, yaw = yaw.roundToInt(), pitch = pitch.roundToInt())
        sent.add(rotation)
        kept[viewer] = rotation
    }

    override fun clearViewerRotation(entity: Entity, viewer: Player) {
        kept.remove(viewer)
    }

    override fun clearViewerRotations(entity: Entity) {
        kept.clear()
    }
}

internal data class SentRotation(val viewer: Player, val yaw: Int, val pitch: Int = 0)
