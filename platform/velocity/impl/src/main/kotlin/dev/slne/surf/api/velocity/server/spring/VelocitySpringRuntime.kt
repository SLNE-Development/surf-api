package dev.slne.surf.api.velocity.server.spring

import com.velocitypowered.api.command.CommandSource
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.plugin.PluginContainer
import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.command.impl.registration.CommandBeans
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.core.server.spring.CommandApiCommandBeans
import dev.slne.surf.api.core.server.spring.SurfEventHandlerBeans
import dev.slne.surf.api.core.server.spring.beanNamesDeclaringMethodsAnnotated
import dev.slne.surf.api.spring.ManualListenerRegistration
import dev.slne.surf.api.spring.PluginPresence
import dev.slne.surf.api.spring.context.*
import dev.slne.surf.api.velocity.event.VelocityListener
import dev.slne.surf.api.velocity.plugin.SurfVelocityPlugin
import dev.slne.surf.api.velocity.plugin.SurfVelocityPluginRuntime
import dev.slne.surf.api.velocity.server.command.VelocityCommandRegistrar
import dev.slne.surf.api.velocity.server.command.velocityCommandRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.springframework.beans.factory.findAnnotationOnBean
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.getBeanNamesForAnnotation
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.nio.file.Path
import java.util.*

/**
 * surf-api's Spring runtime for the plugins of a Velocity proxy.
 *
 * A plugin's context is built and its load hooks run when Guice injects the members of the
 * plugin's main class, through [load]. Velocity creates plugins one after another in dependency
 * order, so the contexts of a plugin's dependencies exist by then. Velocity has no phase of its
 * own for enabling and disabling plugins, so surf-api's plugin drives them from its
 * `ProxyInitializeEvent` and `ProxyShutdownEvent` handlers: [enablePlugins] enables the plugins in
 * the order they loaded, [disablePlugins] disables them in reverse, and [closePlugins] closes
 * whatever is left. The enable handler runs right after the `PostOrder.FIRST` handlers, where
 * LuckPerms enables, and the disable handler right before the `PostOrder.LAST` ones, so the hooks
 * of a plugin find its dependencies running.
 *
 * Enabling a plugin registers its listener beans, commands and event bus listeners before its
 * enable hooks run. A plugin that fails to enable is disabled and closed again; the others
 * continue. A plugin whose creation failed after its context loaded is closed without being
 * enabled.
 *
 * Every plugin context and surf-api's root context hold a command registry of their own. Its
 * commands of the DSL reach [VelocityCommandRegistrar] once the enable succeeded, so a failed
 * enable offers none.
 *
 * A plugin's event bus listeners are unregistered before its disable hooks run, so an event fired
 * from then on, also by a hook, does not reach them. A failure to unregister is logged and does not
 * stop the hooks. Velocity's own listeners stay registered until the hooks have run.
 *
 * Listener beans are registered while Velocity fires `ProxyInitializeEvent`, so their handlers for
 * that event never run; beans use [dev.slne.surf.api.spring.SurfLifecycle.onEnable] instead.
 *
 * Velocity has no main thread, so the load hooks block the thread that creates the plugin.
 *
 * @param pluginsDirectory the directory Velocity loads plugins from; a plugin's data folder is the
 * folder named after its id in it
 * @param commandLabels the labels of the proxy's dispatcher, shared by all command registries
 */
internal class VelocitySpringRuntime(
    private val server: ProxyServer,
    private val rootContext: ConfigurableApplicationContext,
    private val pluginsDirectory: Path,
    private val commandLabels: CommandLabels,
) : SurfVelocityPluginRuntime {

    private val log = logger()
    private val contexts = SurfContextManager(
        bootstrapRoot = rootContext,
        presence = PluginPresence(server.pluginManager::isLoaded),
    )
    private val loaded = LinkedHashMap<String, VelocityPluginState>()

    /**
     * The context of every plugin that loaded, guarded by the monitor of [loaded] and kept after
     * the plugin's disable, so that its listeners keep resolving to its scope.
     */
    private val listening = LinkedHashMap<String, PluginContext>()

    override fun load(plugin: SurfVelocityPlugin, container: PluginContainer) {
        val descriptor = describe(plugin, container)

        val coroutineScope = surfCoroutineScope(
            descriptor.name,
            descriptor.classLoader,
            Dispatchers.Default,
        )
        val commands = velocityCommandRegistry(descriptor.name, coroutineScope, commandLabels)
        val pluginContext = contexts.start(descriptor, coroutineScope) { context ->
            context.beanFactory.registerSingleton(PROXY_BEAN, server)
            context.beanFactory.registerSingleton(PLUGIN_CONTAINER_BEAN, container)
            context.registerFallbackInstance(
                PLUGIN_LOGGER_BEAN,
                ComponentLogger::class.java,
                ComponentLogger.logger(descriptor.name),
            )
            context.registerBeanDefinition(PLUGIN_INSTANCE_BEAN, instanceDefinition(plugin))
            CommandBeans.define(context, commands)
        }

        try {
            runBlocking { pluginContext.load() }
        } catch (exception: Throwable) {
            contexts.close(descriptor.name)
            throw exception
        }

        synchronized(loaded) {
            loaded[descriptor.name] = VelocityPluginState(plugin, pluginContext, commands)
            listening[descriptor.name] = pluginContext
        }
    }

    /**
     * Registers the listener beans of surf-api's root context for surf-api's [plugin], the same way
     * a plugin's own are registered when it enables.
     */
    fun registerRootListeners(plugin: Any) {
        for (listener in velocityListeners(listOf(rootContext), plugin)) {
            server.eventManager.register(plugin, listener)
        }
    }

    /**
     * Completes [registry] and offers its commands, which run on the executor of [plugin]. Call it
     * once the enable of their owner succeeded.
     */
    fun publishCommands(plugin: Any, registry: OwnedCommandRegistry<CommandSource>) {
        if (registry.complete().isEmpty()) return

        rootContext.getBean<VelocityCommandRegistrar>().publish(plugin, registry)
    }

    /**
     * The coroutine scope of the plugin whose class loader defined [listener]'s class, or `null` if
     * no plugin did.
     *
     * A plugin stays resolvable from its load on, so a handler that Velocity dispatches while the
     * plugin's disable hooks run still belongs to the plugin's scope. Afterwards, Velocity still
     * dispatches to the listeners the plugin registered itself, and to its main instance; the
     * scope is cancelled then, so their handlers start cancelled instead of running against a
     * closed context or in surf-api's scope.
     */
    fun coroutineScopeOf(listener: Any): CoroutineScope? {
        val classLoader = listener.javaClass.classLoader

        return synchronized(loaded) {
            listening.values
                .firstOrNull { context -> context.descriptor.classLoader === classLoader }
                ?.coroutineScope
        }
    }

    /**
     * Enables every loaded plugin, in the order the plugins were constructed.
     */
    suspend fun enablePlugins() {
        for (state in snapshot()) {
            if (!isRegistered(state)) {
                log.atSevere()
                    .log("Plugin '%s' failed to construct and is not enabled", state.name)
                discard(state)
                continue
            }

            try {
                enable(state)
            } catch (exception: Throwable) {
                log.atSevere()
                    .withCause(exception)
                    .log("Plugin '%s' failed to enable and is disabled", state.name)
                disableLogging(state)
            }
        }
    }

    /**
     * Disables every loaded plugin and closes its contexts, in the reverse order of
     * [enablePlugins].
     */
    suspend fun disablePlugins() {
        for (context in snapshot().asReversed()) {
            disableLogging(context)
        }
    }

    /**
     * Closes every plugin context that is still open.
     */
    fun closePlugins() {
        val remaining = synchronized(loaded) {
            val states = loaded.values.toList()
            loaded.clear()

            states
        }

        for (state in remaining) {
            unregisterEventHandlers(state)
        }

        contexts.closeAll()
    }

    private suspend fun enable(state: VelocityPluginState) {
        val beanContexts = state.pluginContext.beanContexts

        state.velocityListeners = velocityListeners(beanContexts, state.plugin)

        for (velocityListener in state.velocityListeners) {
            server.eventManager.register(state.plugin, velocityListener)
        }

        CommandApiCommandBeans.register(beanContexts)
        CommandBeans.register(beanContexts, state.commands)
        SurfEventHandlerBeans.register(beanContexts, state.surfEventListeners)

        state.pluginContext.enable()
        publishCommands(state.plugin, state.commands)
    }

    private suspend fun disableLogging(state: VelocityPluginState) {
        try {
            disable(state)
        } catch (exception: Throwable) {
            log.atSevere()
                .withCause(exception)
                .log("Plugin '%s' failed to disable", state.name)
        }
    }

    private suspend fun disable(state: VelocityPluginState) {
        val removed = synchronized(loaded) { loaded.remove(state.name, state) }
        if (!removed) return

        try {
            unregisterEventHandlers(state)
            state.pluginContext.disable()
        } finally {
            unregisterVelocityListeners(state)
            contexts.close(state.name)
        }
    }

    /**
     * Stops the plugin's event bus listeners from receiving events, without throwing, so that the
     * plugin's disable hooks and the other plugins' phases still run.
     */
    private fun unregisterEventHandlers(state: VelocityPluginState) {
        try {
            SurfEventHandlerBeans.unregister(state.surfEventListeners)
        } catch (exception: Throwable) {
            log.atSevere()
                .withCause(exception)
                .log("Failed to unregister the event bus listeners of '%s'", state.name)
        } finally {
            state.surfEventListeners.clear()
        }
    }

    private fun unregisterVelocityListeners(state: VelocityPluginState) {
        for (listener in state.velocityListeners) {
            runCatching { server.eventManager.unregisterListener(state.plugin, listener) }
                .onFailure {
                    log.atSevere()
                        .withCause(it)
                        .log("Failed to unregister a listener of '%s'", state.name)
                }
        }
    }

    /**
     * Whether Velocity registered the plugin, which it only does once Guice finished creating it;
     * the context is loaded while Guice injects the plugin's members, before the injection of a
     * subclass member can still fail.
     */
    private fun isRegistered(state: VelocityPluginState): Boolean {
        return server.pluginManager.fromInstance(state.plugin).isPresent
    }

    /**
     * Closes the contexts of a plugin that never enabled, without running its disable hooks.
     */
    private fun discard(state: VelocityPluginState) {
        val removed = synchronized(loaded) { loaded.remove(state.name, state) }

        if (removed) {
            contexts.close(state.name)
        }
    }

    private fun snapshot(): List<VelocityPluginState> {
        return synchronized(loaded) { loaded.values.toList() }
    }

    private fun describe(plugin: SurfVelocityPlugin, container: PluginContainer): PluginDescriptor {
        val type = plugin.javaClass
        val description = container.description

        return PluginDescriptor(
            name = description.id,
            classLoader = type.classLoader,
            source = Path.of(type.protectionDomain.codeSource.location.toURI()),
            basePackages = listOf(type.packageName),
            dependencies = description.dependencies.map { it.id },
            aliases = description.providedIds.toList(),
            dataDirectory = pluginsDirectory.resolve(description.id),
        )
    }

    /**
     * A primary bean definition for [plugin] under its concrete type.
     *
     * Velocity creates the instance, but the context manages it like any other singleton: it
     * injects `@Autowired` members and runs the `Aware` callbacks, `@PostConstruct` and every
     * `BeanPostProcessor` on it, and calls `@PreDestroy` and `DisposableBean.destroy` when it
     * closes. Only the inferred `close()` or `shutdown()` call is suppressed.
     */
    private fun instanceDefinition(plugin: SurfVelocityPlugin): RootBeanDefinition {
        return RootBeanDefinition(plugin.javaClass).apply {
            setInstanceSupplier { plugin }
            isPrimary = true
            destroyMethodName = ""
        }
    }

    companion object {
        private const val PROXY_BEAN = "surfProxyServer"
        private const val PLUGIN_CONTAINER_BEAN = "surfPluginContainer"
        private const val PLUGIN_INSTANCE_BEAN = "surfPluginInstance"
        private const val PLUGIN_LOGGER_BEAN = "surfPluginLogger"

        /**
         * Adds [server] and [commands], the command registry of surf-api, to its root [context].
         */
        fun registerRootBeans(
            context: AnnotationConfigApplicationContext,
            server: ProxyServer,
            commands: OwnedCommandRegistry<CommandSource>,
        ) {
            context.beanFactory.registerSingleton(PROXY_BEAN, server)
            CommandBeans.define(context, commands)
        }
    }
}

/**
 * What the runtime keeps per loaded plugin.
 */
private class VelocityPluginState(
    val plugin: SurfVelocityPlugin,
    val pluginContext: PluginContext,
    val commands: OwnedCommandRegistry<CommandSource>,
) {
    val name: String get() = pluginContext.descriptor.name

    @Volatile
    var velocityListeners: List<Any> = emptyList()

    /**
     * The event bus listeners registered when the plugin was enabled.
     */
    val surfEventListeners: MutableList<Any> = Collections.synchronizedList(ArrayList())
}

/**
 * The singleton beans of [contexts] with `@Subscribe` methods, except those marked with
 * [ManualListenerRegistration] and except [plugin], which Velocity registers as a listener on its
 * own and refuses to register a second time.
 *
 * Only the beans defined in each context itself are considered, never those of its ancestors.
 *
 * @throws IllegalStateException if a bean marked with [VelocityListener] has no `@Subscribe` method
 */
private fun velocityListeners(
    contexts: List<ConfigurableApplicationContext>,
    plugin: Any,
): List<Any> {
    return contexts.flatMap(::velocityListeners).filter { it !== plugin }
}

private fun velocityListeners(context: ConfigurableApplicationContext): List<Any> {
    val names = beanNamesDeclaringMethodsAnnotated(context, Subscribe::class.java)

    for (name in context.getBeanNamesForAnnotation<VelocityListener>()) {
        check(name in names) {
            "Bean '$name' is annotated with @VelocityListener but has no @Subscribe method"
        }
    }

    return names
        .filter { name ->
            context.findAnnotationOnBean<ManualListenerRegistration>(name) == null
        }
        .map(context::getBean)
}
