package dev.slne.standalone.disableorder

import dev.slne.surf.api.event.SurfEventHandler
import dev.slne.surf.api.event.SurfSyncEvent
import dev.slne.surf.api.spring.SurfLifecycle
import org.springframework.stereotype.Component
import java.util.concurrent.CopyOnWriteArrayList

/**
 * What the disable-order fixture application received, in order.
 */
object DisableOrder {
    val handled = CopyOnWriteArrayList<String>()
    val hooks = CopyOnWriteArrayList<String>()

    @Volatile
    var failEnable = false

    fun reset() {
        handled.clear()
        hooks.clear()
        failEnable = false
    }
}

class DisableOrderEvent(val phase: String) : SurfSyncEvent()

@Component
class DisableOrderListener {

    @SurfEventHandler
    fun onEvent(event: DisableOrderEvent) {
        DisableOrder.handled += event.phase
    }
}

/**
 * Fires a [DisableOrderEvent] from its enable and disable hooks, so a test can see which of them
 * [DisableOrderListener] still receives.
 */
@Component
class DisableOrderHooks : SurfLifecycle {

    override suspend fun onEnable() {
        DisableOrderEvent("enable").call()
        DisableOrder.hooks += "enable"

        check(!DisableOrder.failEnable) { "enable fails on purpose" }
    }

    override suspend fun onDisable() {
        DisableOrderEvent("disable").call()
        DisableOrder.hooks += "disable"
    }
}
