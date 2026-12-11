package dev.slne.surf.api.paper.server.spring.fixture.mixed

import dev.slne.surf.api.paper.event.SingleListener
import org.bukkit.event.Event
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.springframework.stereotype.Component

class FixtureEvent : Event() {

    override fun getHandlers(): HandlerList = handlerList

    companion object {
        private val handlerList = HandlerList()

        @JvmStatic
        fun getHandlerList(): HandlerList = handlerList
    }
}

@Component
class FixtureSingleListener : SingleListener<FixtureEvent>(
    priority = EventPriority.HIGH,
    ignoreCancelled = true,
) {

    val received = ArrayList<FixtureEvent>()

    override fun FixtureEvent.onEvent() {
        received.add(this)
    }
}

@Component
class FixturePlainListener : Listener
