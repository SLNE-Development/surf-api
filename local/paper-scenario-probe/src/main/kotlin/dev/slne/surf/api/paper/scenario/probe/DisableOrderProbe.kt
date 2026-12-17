package dev.slne.surf.api.paper.scenario.probe

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.event.SurfEventHandler
import dev.slne.surf.api.event.SurfSyncEvent
import dev.slne.surf.api.spring.SurfLifecycle
import org.springframework.stereotype.Component

/**
 * An event that only the probe's [DisableOrderLog] listens to, fired in two phases to show whether
 * the listener is still registered.
 *
 * @property phase [DisableOrderEvent.RUNNING] or [DisableOrderEvent.DISABLE]
 */
class DisableOrderEvent(val phase: String) : SurfSyncEvent() {

    companion object {
        const val RUNNING = "running"
        const val DISABLE = "disable"
    }
}

/**
 * Logs every [DisableOrderEvent] it receives as the event `disable-order-handled <phase>`.
 */
@Component
class DisableOrderLog {

    private val log = logger()

    @SurfEventHandler
    fun onDisableOrder(event: DisableOrderEvent) {
        log.atInfo()
            .log("%s %s %s", ProbeProtocol.EVENT, HANDLED_EVENT, event.phase)
    }

    companion object {
        const val HANDLED_EVENT = "disable-order-handled"
    }
}

/**
 * Fires a [DisableOrderEvent] in the probe's disable phase and logs the event
 * `disable-order-hook-done disable` after the dispatch returned.
 *
 * A listener that is still registered logs its line between the start of the phase and this one.
 */
@Component
class DisableOrderHook : SurfLifecycle {

    private val log = logger()

    override suspend fun onDisable() {
        DisableOrderEvent(DisableOrderEvent.DISABLE).call()

        log.atInfo()
            .log("%s %s %s", ProbeProtocol.EVENT, HOOK_DONE_EVENT, DisableOrderEvent.DISABLE)
    }

    companion object {
        const val HOOK_DONE_EVENT = "disable-order-hook-done"
    }
}

/**
 * `fire-disable-order-event`: fires a [DisableOrderEvent] of the phase [DisableOrderEvent.RUNNING]
 * while the probe is enabled.
 */
@Component
class FireDisableOrderEventProbe : ProbeAction {

    override val name = "fire-disable-order-event"

    override suspend fun run(arguments: List<String>): String {
        DisableOrderEvent(DisableOrderEvent.RUNNING).call()

        return "ok"
    }
}
