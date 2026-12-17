package dev.slne.minestom.fixtures.disableorder

import dev.slne.surf.api.event.SurfEventHandler
import dev.slne.surf.api.event.SurfSyncEvent
import dev.slne.surf.api.minestom.plugin.SurfMinestomPlugin
import dev.slne.surf.api.spring.SurfLifecycle
import org.springframework.stereotype.Component
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A plugin whose enable and disable hooks each fire a [DisableOrderEvent], so a test can see which
 * of them its event handler bean still receives.
 */
class DisableOrderPlugin : SurfMinestomPlugin() {
    companion object {
        val handled = CopyOnWriteArrayList<String>()
        val hooks = CopyOnWriteArrayList<String>()

        @Volatile
        var failEnable = false
    }
}

class DisableOrderEvent(val phase: String) : SurfSyncEvent()

@Component
class DisableOrderListener {

    @SurfEventHandler
    fun onEvent(event: DisableOrderEvent) {
        DisableOrderPlugin.handled += event.phase
    }
}

@Component
class DisableOrderHooks : SurfLifecycle {

    override suspend fun onEnable() {
        DisableOrderEvent("enable").call()
        DisableOrderPlugin.hooks += "enable"

        check(!DisableOrderPlugin.failEnable) { "enable fails on purpose" }
    }

    override suspend fun onDisable() {
        DisableOrderEvent("disable").call()
        DisableOrderPlugin.hooks += "disable"
    }
}
