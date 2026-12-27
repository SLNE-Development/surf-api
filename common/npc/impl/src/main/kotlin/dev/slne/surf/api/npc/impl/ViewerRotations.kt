package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.NpcRotationType
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot

/**
 * A rotation of an NPC for one viewer.
 *
 * @property yaw the yaw of head and body in degrees
 * @property pitch the pitch in degrees
 * @property isTowardsViewer `false` if this is the rotation of the NPC itself, which ends the
 *   rotation for this viewer
 */
@InternalSurfApi
data class NpcRotation(
    val yaw: Float,
    val pitch: Float,
    val isTowardsViewer: Boolean,
)

/**
 * The rotations that one NPC body has sent to its viewers.
 *
 * With [NpcRotationType.PER_PLAYER] the NPC turns towards every viewer within 20 blocks, unless it
 * sleeps. The platform asks for every viewer of the body each [PERIOD_TICKS] ticks.
 *
 * Thread-safe.
 */
@InternalSurfApi
class ViewerRotations {

    private val sentByViewer = ConcurrentHashMap<UUID, SentRotation>()

    /**
     * Returns what to send to the viewer now, and remembers it as sent.
     *
     * A rotation towards the viewer is sent again once its yaw or pitch differs by 2 of the 256
     * steps of the protocol, or once it is stale. A viewer who was turned to gets the rotation of
     * the NPC once when the NPC stops turning towards them.
     *
     * @param state the current state of the NPC
     * @param offsetX the way from the eyes of the NPC to the eyes of the viewer along x, in blocks;
     *   [offsetY] and [offsetZ] likewise
     * @return the rotation, or `null` if the viewer already sees the right one
     */
    fun rotationToSend(
        playerUuid: UUID,
        state: NpcState,
        offsetX: Double,
        offsetY: Double,
        offsetZ: Double,
    ): NpcRotation? {
        val squaredDistance = offsetX * offsetX + offsetY * offsetY + offsetZ * offsetZ
        val isTurning = state.rotationType == NpcRotationType.PER_PLAYER &&
            state.pose != NpcPose.SLEEPING &&
            squaredDistance <= RANGE * RANGE
        val target = if (isTurning) {
            rotationTowards(offsetX = offsetX, offsetY = offsetY, offsetZ = offsetZ)
        } else {
            ownRotation(state)
        }

        var toSend: NpcRotation? = null
        sentByViewer.compute(playerUuid) { _, sent ->
            when {
                !isTurning -> {
                    if (sent != null) {
                        toSend = target
                    }

                    null
                }

                sent != null && !sent.isStale && !sent.rotation.differsFrom(target) -> sent

                else -> {
                    toSend = target

                    SentRotation(target)
                }
            }
        }

        return toSend
    }

    /**
     * Forgets what the viewer got, for one who sees the rotation of the NPC again, such as after a
     * new spawn packet.
     */
    fun forget(playerUuid: UUID) {
        sentByViewer.remove(playerUuid)
    }

    /**
     * Sends the viewer's rotation again next time, after something else may have replaced it on the
     * client.
     */
    fun markStale(playerUuid: UUID) {
        sentByViewer.computeIfPresent(playerUuid) { _, sent -> sent.copy(isStale = true) }
    }

    /**
     * [markStale] for every viewer, after the NPC got another yaw or pitch.
     */
    fun markAllStale() {
        for (playerUuid in sentByViewer.keys) {
            markStale(playerUuid)
        }
    }

    private fun ownRotation(state: NpcState): NpcRotation {
        return NpcRotation(
            yaw = state.location.yaw,
            pitch = state.location.pitch,
            isTowardsViewer = false,
        )
    }

    private fun rotationTowards(offsetX: Double, offsetY: Double, offsetZ: Double): NpcRotation {
        val yaw = Math.toDegrees(atan2(-offsetX, offsetZ))
        val pitch = Math.toDegrees(-atan2(offsetY, hypot(offsetX, offsetZ)))

        return NpcRotation(yaw = yaw.toFloat(), pitch = pitch.toFloat(), isTowardsViewer = true)
    }

    private fun NpcRotation.differsFrom(other: NpcRotation): Boolean {
        return stepsBetween(yaw, other.yaw) >= THRESHOLD_STEPS ||
            stepsBetween(pitch, other.pitch) >= THRESHOLD_STEPS
    }

    /**
     * The distance between two angles around the circle, in the steps that the protocol sends.
     */
    private fun stepsBetween(first: Float, second: Float): Int {
        val difference = (angleStep(first) - angleStep(second)).toByte()

        return abs(difference.toInt())
    }

    private fun angleStep(degrees: Float): Int = floor(degrees * 256 / 360).toInt()

    private data class SentRotation(val rotation: NpcRotation, val isStale: Boolean = false)

    @InternalSurfApi
    companion object {
        /**
         * How often the platform asks for the rotations, in server ticks.
         */
        const val PERIOD_TICKS = 2

        private const val RANGE = 20.0
        private const val THRESHOLD_STEPS = 2
    }
}
