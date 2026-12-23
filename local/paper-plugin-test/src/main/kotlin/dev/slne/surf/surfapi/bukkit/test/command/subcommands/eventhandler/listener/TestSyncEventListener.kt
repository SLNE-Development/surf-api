package dev.slne.surf.surfapi.bukkit.test.command.subcommands.eventhandler.listener

import dev.slne.surf.api.event.SurfEventBus
import dev.slne.surf.api.event.SurfEventHandler
import dev.slne.surf.surfapi.bukkit.test.command.subcommands.eventhandler.event.TestSyncEvent

object TestSyncEventListener {
    private var lastEvent: TestSyncEvent? = null

    fun register() {
        SurfEventBus.instance.registerListeners(this)
    }

    fun unregister() {
        SurfEventBus.instance.unregisterListeners(this)
    }

    fun getLastEvent(): TestSyncEvent? = lastEvent

    fun clearLastEvent() {
        lastEvent = null
    }

    @SurfEventHandler
    private fun onTestSyncEvent(event: TestSyncEvent) {
        lastEvent = event
    }
}
