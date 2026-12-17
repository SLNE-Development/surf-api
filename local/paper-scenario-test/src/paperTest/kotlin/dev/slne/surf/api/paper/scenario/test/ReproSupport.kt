package dev.slne.surf.api.paper.scenario.test

import org.geysermc.mcprotocollib.protocol.packet.ingame.serverbound.ServerboundChatCommandPacket
import java.time.Duration

/**
 * Polls [condition] every [POLL] until it holds or [timeout] passes, and returns whether it held.
 */
internal fun pollUntil(timeout: Duration = REPRO_TIMEOUT, condition: () -> Boolean): Boolean {
    val deadline = System.nanoTime() + timeout.toNanos()

    while (System.nanoTime() < deadline) {
        if (condition()) return true

        Thread.sleep(POLL.toMillis())
    }

    return condition()
}

/**
 * Asks the probe for [action] until its reply satisfies [accepted] or [REPRO_TIMEOUT] passes, and
 * returns the last reply.
 */
internal fun Probe.awaitReply(
    action: String,
    vararg arguments: Any,
    accepted: (String) -> Boolean,
): String {
    var reply = request(action, *arguments)

    pollUntil {
        reply = request(action, *arguments)
        accepted(reply)
    }

    return reply
}

/**
 * Runs the command [command], written without the slash, as the bot's player.
 */
internal fun Bot.runCommand(command: String) {
    send(ServerboundChatCommandPacket(command))
}

internal val REPRO_TIMEOUT: Duration = Duration.ofSeconds(10)

private val POLL: Duration = Duration.ofMillis(100)
