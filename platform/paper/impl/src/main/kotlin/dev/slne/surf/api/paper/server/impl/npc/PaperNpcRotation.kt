package dev.slne.surf.api.paper.server.impl.npc

import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent
import dev.slne.surf.api.npc.NpcRotationType
import dev.slne.surf.api.npc.impl.NpcRotation
import dev.slne.surf.api.npc.impl.NpcState
import dev.slne.surf.api.npc.impl.ViewerRotations
import dev.slne.surf.api.paper.event.BukkitListener
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import io.papermc.paper.event.player.PlayerTrackEntityEvent
import io.papermc.paper.event.player.PlayerUntrackEntityEvent
import io.papermc.paper.threadedregions.scheduler.ScheduledTask
import org.bukkit.entity.Mannequin
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import java.util.*

/**
 * What the players who track one mannequin see of its rotation.
 *
 * With [NpcRotationType.PER_PLAYER] a task of the mannequin turns it towards each of them, as
 * [ViewerRotations] decides. A player who starts to track the mannequin sees the rotation of the
 * NPC until the next run of that task.
 *
 * Confined to the thread that owns the mannequin.
 */
@OptIn(NmsUseWithCaution::class)
internal class PaperNpcRotation(
    private val platform: PaperNpcPlatform,
    private val mannequin: Mannequin,
) {

    private val rotations = ViewerRotations()
    private val trackingPlayers = HashMap<UUID, Player>()

    private var shownState: NpcState? = null
    private var turningTask: ScheduledTask? = null

    fun track(player: Player) {
        trackingPlayers[player.uniqueId] = player
        forget(player)
    }

    fun untrack(player: Player) {
        trackingPlayers.remove(player.uniqueId)
        forget(player)
    }

    /**
     * Turns the mannequin as [state], which it shows now, says.
     *
     * @param isRotationChanged whether the mannequin got another yaw or pitch, which the server
     *   sends to every player
     */
    fun show(state: NpcState, isRotationChanged: Boolean) {
        shownState = state

        if (state.rotationType != NpcRotationType.PER_PLAYER) {
            stopTurning()
            return
        }

        if (turningTask == null) {
            turningTask = platform.repeat(
                mannequin,
                periodTicks = ViewerRotations.PERIOD_TICKS.toLong(),
                task = ::turn,
            )
        }
        if (isRotationChanged) {
            platform.delay(mannequin, delayTicks = RESEND_DELAY_TICKS, task = ::turnAgain)
        }
    }

    /**
     * Ends the turning of a mannequin that left the world.
     */
    fun close() {
        turningTask?.cancel()
        turningTask = null
        platform.rotationBridge.clearViewerRotations(mannequin)
    }

    private fun stopTurning() {
        val task = turningTask ?: return
        task.cancel()
        turningTask = null

        turn()
    }

    private fun turnAgain() {
        rotations.markAllStale()
        turn()
    }

    private fun turn() {
        val state = shownState ?: return
        val x = mannequin.x
        val eyeY = mannequin.y + mannequin.eyeHeight
        val z = mannequin.z

        for (player in trackingPlayers.values) {
            if (!platform.isOwnedByCurrentThread(player)) continue

            val rotation = rotations.rotationToSend(
                playerUuid = player.uniqueId,
                state = state,
                offsetX = player.x - x,
                offsetY = player.y + player.eyeHeight - eyeY,
                offsetZ = player.z - z,
            ) ?: continue

            send(player, rotation)
        }
    }

    private fun send(player: Player, rotation: NpcRotation) {
        val bridge = platform.rotationBridge
        bridge.setViewerRotation(mannequin, player, yaw = rotation.yaw, pitch = rotation.pitch)

        if (!rotation.isTowardsViewer) {
            bridge.clearViewerRotation(mannequin, player)
        }
    }

    private fun forget(player: Player) {
        rotations.forget(player.uniqueId)
        platform.rotationBridge.clearViewerRotation(mannequin, player)
    }

    private companion object {
        /**
         * The server sends a new rotation of a mannequin within two ticks of the change. An angle
         * sent this many ticks after it replaces that rotation on the client.
         */
        const val RESEND_DELAY_TICKS = 2L
    }
}

/**
 * Tells the [PaperNpcRotation] of a mannequin who tracks it, and when it leaves the world.
 *
 * The server fires these events on the thread that owns the mannequin. A player also untracks it
 * when the player quits or the mannequin is removed.
 */
@BukkitListener
internal class PaperNpcRotationListener(private val platform: PaperNpcPlatform) : Listener {

    /**
     * A listener that ran before may have hidden the entity again. The player has then untracked
     * it before this call, and no later untrack event follows.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onTrack(event: PlayerTrackEntityEvent) {
        val rotation = platform.rotations[event.entity.uniqueId] ?: return

        if (event.player.canSee(event.entity)) {
            rotation.track(event.player)
        }
    }

    @EventHandler
    fun onUntrack(event: PlayerUntrackEntityEvent) {
        platform.rotations[event.entity.uniqueId]?.untrack(event.player)
    }

    @EventHandler
    fun onRemoveFromWorld(event: EntityRemoveFromWorldEvent) {
        platform.rotations.remove(event.entity.uniqueId)?.close()
    }
}
