package dev.slne.surf.api.velocity.server.command

import com.velocitypowered.api.proxy.Player
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.velocity.command.CommandRefresh
import dev.slne.surf.api.velocity.server.VelocityCtd
import kotlinx.coroutines.*
import kotlinx.coroutines.future.await
import org.springframework.stereotype.Component
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private val MERGE_WINDOW = 50.milliseconds
private val SEND_TIMEOUT = 10.seconds

/**
 * Sends a player the command list again through [VelocityCtd.sendAvailableCommands], on [scope].
 *
 * A send starts [MERGE_WINDOW] after the first call that no earlier send covers, so calls that
 * arrive together send one list. A player has one send of this class at a time: a call during a
 * send leads to one more after it, so that an older list of this class cannot overtake a newer one.
 * A list that Velocity sends on its own is not ordered with them.
 *
 * A send that takes longer than [SEND_TIMEOUT], because a listener of the command list event never
 * finishes, no longer holds back later ones.
 */
@Component
internal class CommandRefresher(private val scope: CoroutineScope) : CommandRefresh {

    /**
     * The players whose lists are being sent. The value tells whether a call is not covered by a
     * send yet.
     */
    private val requested = ConcurrentHashMap<Player, Boolean>()
    private val log = logger()

    override fun refresh(player: Player) {
        if (requested.put(player, true) != null) return

        scope.launch { sendRequested(player) }
    }

    private suspend fun sendRequested(player: Player) {
        do {
            delay(MERGE_WINDOW)
            requested[player] = false
            send(player)
        } while (!requested.remove(player, false))
    }

    private suspend fun send(player: Player) {
        try {
            withTimeout(SEND_TIMEOUT) { VelocityCtd.sendAvailableCommands(player).await() }
        } catch (error: Throwable) {
            currentCoroutineContext().ensureActive()
            log.atWarning()
                .withCause(error)
                .log("Failed to send %s the command list.", player.username)
        }
    }
}
