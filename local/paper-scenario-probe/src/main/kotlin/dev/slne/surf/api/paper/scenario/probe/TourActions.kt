package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.common.util.logger
import kotlinx.coroutines.CancellationException

private object TourFailures {
    val log = logger()
}

/**
 * Runs the tour probe action [action] and logs the stack trace of an exception before it
 * becomes the request's error reply, which carries only the exception's message.
 *
 * The tours read the log for the surf-api frame that threw.
 */
internal suspend fun <T> tourAction(action: String, block: suspend () -> T): T {
    try {
        return block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        TourFailures.log.atWarning()
            .withCause(failure)
            .log("The tour action '%s' failed", action)

        throw failure
    }
}
