package dev.slne.surf.api.npc.impl

import dev.slne.surf.api.npc.NpcPose
import dev.slne.surf.api.npc.NpcRotationType
import dev.slne.surf.api.npc.impl.ViewerRotations.Companion.STALE
import dev.slne.surf.api.shared.api.util.InternalSurfApi
import java.util.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.sqrt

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
 * sleeps. The platform asks for every viewer of the body each [PERIOD_TICKS] ticks. Most of these
 * calls have nothing to send; such a call allocates nothing and takes no lock.
 *
 * Thread-safe.
 */
@InternalSurfApi
class ViewerRotations {

    /**
     * The packed yaw and pitch steps sent to each viewer who was turned to, with [STALE] if they
     * have to be sent again.
     */
    private val sentByViewer = ConcurrentHashMap<UUID, Int>()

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
        if (!isTurning) return endTurning(playerUuid, state)

        val yaw = Math.toDegrees(atan2(-offsetX, offsetZ)).toFloat()
        val horizontalDistance = sqrt(offsetX * offsetX + offsetZ * offsetZ)
        val pitch = Math.toDegrees(-atan2(offsetY, horizontalDistance)).toFloat()
        val steps = packedSteps(yaw = yaw, pitch = pitch)
        val sent = sentByViewer[playerUuid]
        if (sent != null && !needsSending(sent, steps)) return null

        var toSend: NpcRotation? = null
        sentByViewer.compute(playerUuid) { _, current ->
            if (current != null && !needsSending(current, steps)) {
                current
            } else {
                toSend = NpcRotation(yaw = yaw, pitch = pitch, isTowardsViewer = true)

                steps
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
        sentByViewer.computeIfPresent(playerUuid) { _, sent -> sent or STALE }
    }

    /**
     * [markStale] for every viewer, after the NPC got another yaw or pitch.
     */
    fun markAllStale() {
        for (playerUuid in sentByViewer.keys) {
            markStale(playerUuid)
        }
    }

    /**
     * Returns the rotation of the NPC itself if the viewer was turned to before.
     */
    private fun endTurning(playerUuid: UUID, state: NpcState): NpcRotation? {
        if (!sentByViewer.containsKey(playerUuid)) return null
        sentByViewer.remove(playerUuid) ?: return null

        return NpcRotation(
            yaw = state.location.yaw,
            pitch = state.location.pitch.coerceIn(-MAX_PITCH, MAX_PITCH),
            isTowardsViewer = false,
        )
    }

    private fun packedSteps(yaw: Float, pitch: Float): Int {
        val yawStep = angleStep(yaw) and STEP_MASK
        val pitchStep = angleStep(pitch) and STEP_MASK

        return yawStep or (pitchStep shl Byte.SIZE_BITS)
    }

    private fun needsSending(sent: Int, steps: Int): Boolean {
        return sent and STALE != 0 ||
            stepsBetween(sent, steps) >= THRESHOLD_STEPS ||
            stepsBetween(sent shr Byte.SIZE_BITS, steps shr Byte.SIZE_BITS) >= THRESHOLD_STEPS
    }

    /**
     * The distance around the circle between the angle steps in the lowest byte of [first] and of
     * [second].
     */
    private fun stepsBetween(first: Int, second: Int): Int {
        val difference = (first - second).toByte()

        return abs(difference.toInt())
    }

    /**
     * The angle in the steps of 1/256 of a turn that the protocol sends.
     */
    private fun angleStep(degrees: Float): Int = floor(degrees * 256 / 360).toInt()

    @InternalSurfApi
    companion object {
        /**
         * How often the platform asks for the rotations, in server ticks.
         */
        const val PERIOD_TICKS = 2

        private const val RANGE = 20.0
        private const val THRESHOLD_STEPS = 2
        private const val MAX_PITCH = 90f
        private const val STEP_MASK = 0xFF
        private const val STALE = 1 shl 16
    }
}
