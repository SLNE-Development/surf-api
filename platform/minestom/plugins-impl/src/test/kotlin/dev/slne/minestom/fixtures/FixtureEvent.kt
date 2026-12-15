package dev.slne.minestom.fixtures

import dev.slne.surf.api.event.SurfSyncEvent
import net.minestom.server.event.Event
import java.util.concurrent.CopyOnWriteArrayList

/**
 * An event that the fixture plugins listen to through the surf event bus.
 */
class FixtureEvent : SurfSyncEvent()

/**
 * An event that the fixture plugins listen to through Minestom's event nodes.
 */
class FixtureNodeEvent : Event

/**
 * The order in which the beans of the two-plugin fixture were called.
 */
object FixtureLog {
    val events = CopyOnWriteArrayList<String>()

    operator fun plusAssign(event: String) {
        events += event
    }
}
