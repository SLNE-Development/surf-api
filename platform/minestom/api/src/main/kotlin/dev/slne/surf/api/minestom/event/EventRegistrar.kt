package dev.slne.surf.api.minestom.event

import net.minestom.server.event.Event
import net.minestom.server.event.EventNode

/**
 * Contributes listeners to an event node.
 *
 * A bean of a plugin's context that implements it gets a child node of the plugin's event node,
 * named after the bean, in the plugin's enable phase; the node and the listeners on it are removed
 * when the plugin is disabled. `@ManualListenerRegistration` leaves such a bean to its owner.
 *
 * A server registers an instance on the node of the surf api through
 * `SurfMinestomServerBuilder.listeners`.
 *
 * ```
 * @Component
 * class WelcomeListener : EventRegistrar {
 *     override fun register(node: EventNode<Event>) {
 *         node.addListener<PlayerSpawnEvent> { it.player.sendMessage("Welcome!") }
 *     }
 * }
 * ```
 */
fun interface EventRegistrar {

    /**
     * Adds this registrar's listeners to [node].
     */
    fun register(node: EventNode<Event>)
}
