package dev.slne.surf.api.paper.server.spring

import dev.slne.surf.api.paper.event.BukkitListener
import dev.slne.surf.api.paper.event.SingleListener
import dev.slne.surf.api.paper.event.register
import dev.slne.surf.api.spring.ManualListenerRegistration
import org.bukkit.event.Event
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.beans.factory.findAnnotationOnBean
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.getBeanNamesForAnnotation
import org.springframework.core.GenericTypeResolver
import org.springframework.util.ClassUtils

/**
 * Registers the Bukkit [Listener] beans of a context with Paper.
 *
 * Only the beans defined in the context itself are considered, never those of its ancestors.
 */
internal object BukkitListenerBeans {

    /**
     * Registers the [Listener] beans of [context] for [plugin], except those marked with
     * [ManualListenerRegistration].
     *
     * @throws IllegalStateException if a bean marked with [BukkitListener] is no [Listener], or a
     *   [SingleListener] bean does not state its event type
     */
    fun register(context: ListableBeanFactory, plugin: Plugin) {
        for (name in context.getBeanNamesForAnnotation<BukkitListener>()) {
            check(context.isTypeMatch(name, Listener::class.java)) {
                "Bean '$name' is annotated with @BukkitListener but does not implement Listener"
            }
        }

        val names = context.getBeanNamesForType(Listener::class.java).filter { name ->
            context.findAnnotationOnBean<ManualListenerRegistration>(name) == null
        }

        for (name in names) {
            val listener = context.getBean<Listener>(name)

            if (listener is SingleListener<*>) {
                registerSingleListener(name, listener, plugin)
            } else {
                plugin.server.pluginManager.registerEvents(listener, plugin)
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun registerSingleListener(name: String, listener: SingleListener<*>, plugin: Plugin) {
        val listenerClass = ClassUtils.getUserClass(listener)
        val eventClass = checkNotNull(
            GenericTypeResolver.resolveTypeArgument(listenerClass, SingleListener::class.java),
        ) {
            "SingleListener bean '$name' does not declare its event type as a type argument"
        }

        (listener as SingleListener<Event>).register(plugin, (eventClass as Class<Event>).kotlin)
    }
}
