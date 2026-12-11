package dev.slne.surf.api.paper.event

import dev.slne.surf.api.paper.extensions.pluginManager
import org.bukkit.event.*
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.java.JavaPlugin
import kotlin.reflect.KClass
import kotlin.reflect.cast

/**
 * Shortcut for unregistering all events in this listener.
 */
fun Listener.unregister(): Unit = HandlerList.unregisterAll(this)

fun <T : Event> Listener.register(
    plugin: Plugin,
    eventClass: KClass<T>,
    priority: EventPriority = EventPriority.NORMAL,
    ignoreCancelled: Boolean = false,
    executor: (Listener, Event) -> Unit,
) {
    pluginManager.registerEvent(eventClass.java, this, priority, executor, plugin, ignoreCancelled)
}

/**
 * Registers the event with a custom event [executor].
 *
 * @param T the type of event
 * @param priority the priority when multiple listeners handle this event
 * @param ignoreCancelled if manual cancellation should be ignored
 * @param executor handles incoming events
 */
inline fun <reified T : Event> Listener.register(
    priority: EventPriority = EventPriority.NORMAL,
    ignoreCancelled: Boolean = false,
    noinline executor: (Listener, Event) -> Unit,
) {
    register(
        JavaPlugin.getProvidingPlugin(this::class.java),
        T::class,
        priority,
        ignoreCancelled,
        executor,
    )
}

/**
 * A [Listener] for exactly one event type [T].
 *
 * surf-api registers a bean of a subclass that states [T] through [register] for the plugin that
 * owns its context.
 */
abstract class SingleListener<T : Event>(
    val priority: EventPriority = EventPriority.NORMAL,
    val ignoreCancelled: Boolean = false,
) : Listener {
    abstract fun T.onEvent()
}

/**
 * Registers this listener for [eventClass] under [plugin].
 */
fun <T : Event> SingleListener<T>.register(
    plugin: Plugin,
    eventClass: KClass<T>,
) {
    plugin.server.pluginManager.registerEvent(
        eventClass.java,
        this,
        priority,
        { _, event ->
            if (eventClass.isInstance(event)) {
                eventClass.cast(event).onEvent()
            }
        },
        plugin,
        ignoreCancelled,
    )
}

fun Listener.register(plugin: Plugin): Unit = pluginManager.registerEvents(this, plugin)

@Suppress("NOTHING_TO_INLINE")
inline fun Listener.register(): Unit = register(JavaPlugin.getProvidingPlugin(this::class.java))

fun <T : Event> listen(
    plugin: Plugin,
    eventClass: KClass<T>,
    priority: EventPriority = EventPriority.NORMAL,
    ignoreCancelled: Boolean = false,
    register: Boolean = true,
    onEvent: T.() -> Unit,
): SingleListener<T> {
    val listener = object : SingleListener<T>(priority, ignoreCancelled) {
        override fun T.onEvent() {
            onEvent()
        }
    }

    if (register) {
        listener.register(plugin, eventClass)
    }

    return listener
}

/**
 * Listens to [T] under this plugin.
 *
 * @param T the type of event to listen to
 * @param priority the priority when multiple listeners handle this event
 * @param ignoreCancelled if manual cancellation should be ignored
 * @param register if the event should be registered immediately
 * @param onEvent the event callback
 */
inline fun <reified T : Event> Plugin.listen(
    priority: EventPriority = EventPriority.NORMAL,
    ignoreCancelled: Boolean = false,
    register: Boolean = true,
    noinline onEvent: T.() -> Unit,
): SingleListener<T> {
    return listen(
        plugin = this,
        eventClass = T::class,
        priority = priority,
        ignoreCancelled = ignoreCancelled,
        register = register,
        onEvent = onEvent,
    )
}

fun Cancellable.cancel() {
    isCancelled = true
}
