package dev.slne.surf.api.paper.server.impl.inventory.framework

import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.paper.event.BukkitListener
import dev.slne.surf.api.paper.inventory.framework.ViewOwnership
import me.devnatan.inventoryframework.View
import me.devnatan.inventoryframework.ViewFrame
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.server.PluginDisableEvent
import org.bukkit.plugin.Plugin
import java.util.concurrent.ConcurrentHashMap

/**
 * Closes and unregisters the views of a plugin in its [PluginDisableEvent].
 *
 * The event fires before the plugin's disable phase, so the `onClose` hooks of its open views run
 * while the plugin's coroutine scope and beans are still alive. The frame's own listener reacts
 * only to the disable of the frame owner, surf-api, whose disable phase runs after every plugin
 * that depends on it.
 *
 * The views close on the thread that fires the event. Owners are compared by identity, because
 * `PluginBase` equality is by name.
 */
@BukkitListener
internal class ViewOwnershipImpl(private val viewFrame: ViewFrame) : ViewOwnership, Listener {

    private val log = logger()
    private val ownerByView = ConcurrentHashMap<View, Plugin>()

    override fun record(view: View, owner: Plugin) {
        ownerByView[view] = owner
    }

    override fun forget(view: View) {
        ownerByView.remove(view)
    }

    @EventHandler
    fun onPluginDisable(event: PluginDisableEvent) {
        val ownedViews = ownerByView.entries
            .filter { entry -> entry.value === event.plugin }
            .map { entry -> entry.key }

        for (view in ownedViews) {
            closeAndUnregister(view)
        }
    }

    /**
     * Closes every open context of [view] and unregisters it.
     *
     * `View.closeForEveryone` iterates the set of contexts while each close removes its context
     * from it, which fails with a [ConcurrentModificationException]. The contexts are copied
     * first.
     */
    private fun closeAndUnregister(view: View) {
        ownerByView.remove(view)

        for (context in view.toList()) {
            attempt(view, step = "close") { context.closeForEveryone() }
        }

        attempt(view, step = "unregister") { viewFrame.remove(view) }
    }

    private inline fun attempt(view: View, step: String, action: () -> Unit) {
        try {
            action()
        } catch (failure: RuntimeException) {
            log.atSevere()
                .withCause(failure)
                .log("Could not %s the view %s.", step, view.javaClass.name)
        }
    }
}
