package dev.slne.surf.api.inventory.framework.internal

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import me.devnatan.inventoryframework.RootView

/**
 * The rules `View.register()` enforces on Paper and Minestom.
 *
 * The inventory framework opens a view by its class and initialises its views once, when the frame
 * registers with the server. Registering a second instance of a class would make `open` pick an
 * arbitrary one, and registering after the frame registered would leave the view uninitialised, so
 * both fail at registration instead of when a player opens the view.
 *
 * This is internal infrastructure; call `View.register()` instead.
 */
@InternalSurfApi
object ViewRegistrationRules {

    /**
     * Fails unless [view] may be registered with its frame.
     *
     * Callers hold the frame's monitor around this check and the registration that follows, so two
     * threads cannot both pass it for the same class.
     *
     * @param view the view about to be registered
     * @param isFrameRegistered whether the frame registered with the server already
     * @param findRegisteredByType returns the registered instance of the given class and throws
     *   [IllegalArgumentException] when there is none, like `ViewFrame.getRegisteredViewByType`
     * @throws IllegalStateException if the frame is registered, or the class has an instance
     *   registered
     */
    fun checkRegistrable(
        view: RootView,
        isFrameRegistered: Boolean,
        findRegisteredByType: (Class<*>) -> RootView,
    ) {
        val viewClass = view.javaClass

        check(!isFrameRegistered) {
            "Cannot register ${viewClass.name} after surf-api enabled; register views in " +
                "SurfLifecycle.onLoad."
        }

        val registered = try {
            findRegisteredByType(viewClass)
        } catch (_: IllegalArgumentException) {
            null
        }
        if (registered == null) return

        check(registered !== view) { "View ${viewClass.name} is already registered." }

        error(
            "A view of class ${viewClass.name} is registered already; register one instance per " +
                "class and vary content through open(player, data).",
        )
    }
}
