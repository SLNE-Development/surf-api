package dev.slne.surf.api.minestom.server.plugins.impl

import dev.slne.surf.api.command.CommandRegistrar
import dev.slne.surf.api.command.impl.registration.CommandBeans
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.core.server.spring.SurfEventHandlerBeans
import dev.slne.surf.api.minestom.command.CommandAPICommand
import dev.slne.surf.api.minestom.command.CommandTree
import dev.slne.surf.api.minestom.event.EventRegistrar
import dev.slne.surf.api.spring.ManualListenerRegistration
import dev.slne.surf.api.spring.util.FailureCollector
import net.minestom.server.command.CommandSender
import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import org.springframework.beans.factory.findAnnotationOnBean
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.getBeanNamesForType
import org.springframework.beans.factory.getBeansOfType
import org.springframework.context.ApplicationContext
import org.springframework.context.ConfigurableApplicationContext

/**
 * Registers what the beans of one plugin's contexts declare, in the plugin's enable phase, and
 * removes it again when the plugin is disabled.
 *
 * Registers beans of type [EventNode] as children of the plugin's event node, and gives each
 * [EventRegistrar] bean a child node of its own, named after the bean, to register on. Beans of
 * type [CommandAPICommand] and [CommandTree] and [CommandRegistrar] beans are registered as
 * commands, command beans of the DSL with [commands], which the plugin manager publishes once the
 * enable succeeded, and beans with `@SurfEventHandler` methods as listeners of the `SurfEventBus`.
 * Beans marked with [ManualListenerRegistration], event nodes and registrars alike, are left to
 * their owner. Only beans defined in a context itself count, never those of its ancestors.
 *
 * Commands are attributed to the plugin that is current on the calling thread, so [register] has to
 * run while the plugin's lifecycle runs. What [register] did stays recorded when it fails halfway,
 * so that [unregister] and [unregisterEventHandlers] still remove it. Commands are removed by the
 * plugin manager together with the plugin's other commands. The event bus listeners are removed
 * before the plugin's disable hooks, the event nodes after them. Not thread-safe; the plugin
 * manager calls it from one thread at a time.
 *
 * Minestom's commands are surf's own, not CommandAPI's, so they are registered here rather than
 * through `CommandApiCommandBeans` of the core module.
 */
internal class PluginRegistrations(
    private val pluginNode: EventNode<Event>,
    val commands: OwnedCommandRegistry<CommandSender>,
) {

    private val attachedNodes = ArrayList<EventNode<*>>()
    private val surfEventListeners = ArrayList<Any>()

    /**
     * Registers the beans of [contexts].
     */
    fun register(contexts: List<ConfigurableApplicationContext>) {
        contexts.forEach(::attachEventListeners)
        contexts.forEach(::registerCommands)
        CommandBeans.register(contexts, commands)
        SurfEventHandlerBeans.register(contexts, surfEventListeners)
    }

    /**
     * Removes the event bus listeners [register] added, so that no event fired from then on reaches
     * them.
     *
     * The plugin manager calls it before the plugin's disable hooks; it removes every listener even
     * when one fails and throws the first failure afterwards.
     */
    fun unregisterEventHandlers() {
        val listeners = surfEventListeners.toList()
        surfEventListeners.clear()

        SurfEventHandlerBeans.unregister(listeners)
    }

    /**
     * Removes the event nodes [register] attached.
     */
    fun unregister() {
        val nodes = attachedNodes.toList()
        attachedNodes.clear()

        val failures = FailureCollector()

        for (node in nodes) {
            try {
                pluginNode.removeChild(node)
            } catch (failure: Throwable) {
                failures.add(failure)
            }
        }

        failures.throwIfAny()
    }

    private fun attachEventListeners(context: ApplicationContext) {
        for (name in automaticBeanNames<EventNode<*>>(context)) {
            val node = context.getBean<EventNode<*>>(name)

            pluginNode.addChild(node)
            attachedNodes += node
        }

        for (name in automaticBeanNames<EventRegistrar>(context)) {
            val registrar = context.getBean<EventRegistrar>(name)
            val node = EventNode.all(name)

            pluginNode.addChild(node)
            attachedNodes += node
            registrar.register(node)
        }
    }

    private inline fun <reified T : Any> automaticBeanNames(
        context: ApplicationContext,
    ): List<String> {
        return context.getBeanNamesForType<T>().filter { name ->
            context.findAnnotationOnBean<ManualListenerRegistration>(name) == null
        }
    }

    private fun registerCommands(context: ApplicationContext) {
        for (command in context.getBeansOfType<CommandAPICommand>().values) {
            command.register()
        }

        for (tree in context.getBeansOfType<CommandTree>().values) {
            tree.register()
        }

        context.getBeansOfType<CommandRegistrar>().values.forEach(CommandRegistrar::register)
    }
}
