package dev.slne.surf.api.paper.server.spring

import dev.slne.surf.api.command.impl.registration.CommandBeans
import dev.slne.surf.api.command.impl.registration.CommandLabels
import dev.slne.surf.api.command.impl.registration.CommandOwner
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.common.util.logger
import dev.slne.surf.api.core.server.spring.CommandApiCommandBeans
import dev.slne.surf.api.core.server.spring.SurfEventHandlerBeans
import dev.slne.surf.api.core.server.spring.beansDeclaringMethodsAnnotated
import dev.slne.surf.api.paper.coroutine.PaperDispatchers
import dev.slne.surf.api.paper.coroutine.PaperDispatchersElement
import dev.slne.surf.api.paper.coroutine.PaperSchedulers
import dev.slne.surf.api.paper.coroutine.PluginDispatchers
import dev.slne.surf.api.paper.nms.NmsUseWithCaution
import dev.slne.surf.api.paper.nms.common.*
import dev.slne.surf.api.paper.nms.listener.PacketHandler
import dev.slne.surf.api.paper.nms.listener.SurfPaperPacketListeners
import dev.slne.surf.api.paper.plugin.SurfPaperBootstrapper
import dev.slne.surf.api.paper.plugin.SurfPaperPlugin
import dev.slne.surf.api.paper.plugin.SurfPaperPluginRuntime
import dev.slne.surf.api.paper.server.command.PaperCommandRegistrar
import dev.slne.surf.api.paper.server.placeholder.PlaceholderExpansionBeans
import dev.slne.surf.api.paper.server.placeholder.PlaceholderExpansionRegistration
import dev.slne.surf.api.paper.server.placeholder.SurfPlaceholderHookImpl
import dev.slne.surf.api.spring.PluginPresence
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.spring.context.*
import dev.slne.surf.api.spring.scheduling.registerTaskScheduler
import io.papermc.paper.ServerBuildInfo
import io.papermc.paper.plugin.bootstrap.BootstrapContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import org.bukkit.Bukkit
import org.bukkit.command.CommandSender
import org.bukkit.plugin.Plugin
import org.springframework.beans.factory.getBean
import org.springframework.beans.factory.support.RootBeanDefinition
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.AnnotationConfigApplicationContext
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.seconds

/**
 * surf-api's Spring runtime on Paper: surf-api's two root contexts and the contexts of every surf
 * plugin.
 *
 * The root bootstrap context is built with the runtime, in surf-api's bootstrap phase, and holds
 * surf-api's bootstrap components, the NMS version selected for the server and the
 * [PaperPluginPresence] that `@ConditionalOnPlugin` reads in the root context; the plugins'
 * bootstrap contexts sit below it. The root context with the rest of surf-api's beans is built in
 * surf-api's load phase by [loadRoot]; the plugins' full contexts sit below it.
 *
 * In a plugin's bootstrap phase it builds the plugin's bootstrap context; in the load phase, after
 * Paper created the plugin instance and every plugin's classes are visible, the full context.
 * Lifecycle hooks run blocking on the thread Paper calls the phase on: the main thread for load,
 * enable and disable on Paper, a disable thread of its own on SurfCanvas. Each plugin, and surf-api
 * itself, has [PluginDispatchers] whose lifecycle loop runs the plugin's own main work inside the
 * blocked phase, so a hook can wait for it. The loop takes other plugins' main work only while the
 * phase's thread stands in for the main thread.
 * Every plugin context and surf-api's root context hold a `CoroutineScope` and a
 * `PaperDispatchers` bean; the plugin's are primary, so its beans get its own.
 *
 * In the enable phase it registers the plugin's Bukkit listeners, commands, event bus listeners,
 * packet handlers and placeholder expansions before the plugin's enable hooks run. A plugin
 * whose load phase failed is never enabled: [enable] throws, and Paper disables it. surf-api's own
 * enable phase registers the Bukkit listener and command beans of the root context in the same
 * way, for surf-api's plugin.
 *
 * Every plugin context and surf-api's root context hold a command registry of their own. Its
 * commands of the DSL reach [PaperCommandRegistrar] once the enable succeeded, so a failed enable
 * offers none.
 *
 * Every plugin context holds a [SurfPaperPacketListeners] bean, and the `@PacketHandler` beans of
 * the plugin register on the same owner. On disable, and when the enable fails, the runtime closes
 * the plugin's listeners before the disable hooks run: it unregisters the plugin's
 * `@SurfEventHandler` beans, so no event fired from then on reaches them, and closes the owner,
 * which removes the plugin's packet handlers and waits for the ones that are running. surf-api's
 * own `@PacketHandler` beans, which may take raw packets, register in the root context's enable
 * phase, before the channel injector starts, and close before the root's disable hooks.
 *
 * The plugin's packet lore handlers are unregistered with its listeners and also when its load
 * fails.
 */
@Suppress("UnstableApiUsage")
@OptIn(NmsUseWithCaution::class)
internal class PaperSpringRuntime(private val surfClassLoader: ClassLoader) :
    SurfPaperPluginRuntime {

    private val rootBootstrap = SurfRootContext.create(
        classLoader = surfClassLoader,
        coroutineScope = null,
        bootstrap = true,
        configure = { context ->
            val minecraftVersion = ServerBuildInfo.buildInfo().minecraftVersionId()
            context.beanFactory.registerSingleton(
                NmsVersionResolver.BEAN_NAME,
                NmsVersionResolver.resolve(minecraftVersion),
            )
            context.beanFactory.registerSingleton(PluginPresence.BEAN_NAME, PaperPluginPresence)
        },
    )

    private val contexts = SurfContextManager(rootBootstrap.context, PaperPluginPresence)
    private val plugins = ConcurrentHashMap<String, PaperPluginState>()
    private val log = logger()

    @Volatile
    private var root: SurfRootContext? = null

    @Volatile
    private var rootPlugin: Plugin? = null

    @Volatile
    private var rootPacketListeners: OwnedPacketListeners? = null

    private lateinit var rootDispatchers: PluginDispatchers
    private lateinit var rootScope: CoroutineScope
    private lateinit var rootCommands: OwnedCommandRegistry<CommandSender>

    /**
     * Creates the dispatchers and the coroutine scope of surf-api's own [plugin]; call it before
     * any other root phase.
     */
    fun attachRootPlugin(plugin: Plugin) {
        rootPlugin = plugin
        rootDispatchers = PluginDispatchers(plugin)
        rootScope = surfCoroutineScope(
            ROOT_OWNER,
            surfClassLoader,
            Dispatchers.Default,
            PaperDispatchersElement(rootDispatchers),
        )
    }

    /**
     * Runs one of surf-api's own lifecycle phases blocking on the calling thread, with work for
     * that thread routed into the phase.
     */
    fun <T> runRootPhase(phase: suspend () -> T): T {
        return runBlocking(PaperDispatchersElement(rootDispatchers)) {
            rootDispatchers.lifecycle(phase)
        }
    }

    /**
     * Runs the bootstrap hooks of surf-api's bootstrap components.
     */
    suspend fun bootstrapRoot(): Unit = rootBootstrap.bootstrap()

    /**
     * Builds surf-api's root context, installs it for surf-api's static entry points and runs the
     * load hooks of both root contexts.
     */
    suspend fun loadRoot() {
        rootCommands = createCommandRegistry(ROOT_OWNER, rootScope)

        val root = SurfRootContext.create(
            classLoader = surfClassLoader,
            coroutineScope = rootScope,
            parent = rootBootstrap,
            configure = { context ->
                context.beanFactory.registerSingleton(SERVER_BEAN, Bukkit.getServer())
                context.registerBeanDefinition(ROOT_PLUGIN_BEAN, rootPluginDefinition())
                registerDispatchers(context, rootDispatchers, primary = false)
                CommandBeans.define(context, rootCommands)
            },
        )

        this.root = root
        contexts.attachRoot(root.context)
        SurfContexts.install(root.context)

        rootBootstrap.load()
        root.load()
    }

    /**
     * Lets surf-api's own dispatchers through to Paper, registers the Bukkit listener and command
     * beans of the root context for surf-api's plugin, starts listening for Paper's `COMMANDS`
     * event and runs the enable hooks of both root contexts.
     */
    suspend fun enableRoot() {
        rootDispatchers.enable()
        rootBootstrap.enable()

        val root = root ?: return
        val plugin = attachedRootPlugin()
        BukkitListenerBeans.register(root.context, plugin)
        val registrar = commandRegistrar()
        registrar.listen(plugin)
        CommandBeans.register(listOf(root.context), rootCommands)
        registerRootPacketHandlers(root)
        root.enable()
        registrar.publish(plugin.pluginMeta, rootCommands)
    }

    override fun bootstrap(bootstrapper: SurfPaperBootstrapper, context: BootstrapContext) {
        val descriptor = describe(bootstrapper, context)
        val instance = PluginInstanceHolder(descriptor.name)

        val bootstrap = contexts.bootstrap(descriptor) { bootstrapContext ->
            bootstrapContext.beanFactory.registerSingleton(BOOTSTRAP_CONTEXT_BEAN, context)
            bootstrapContext.registerBeanDefinition(PLUGIN_PROXY_BEAN, instance.proxyDefinition())
        }

        try {
            runBlocking { bootstrap.bootstrap() }
        } catch (exception: Throwable) {
            contexts.close(descriptor.name)
            throw exception
        }

        plugins[descriptor.name] = PaperPluginState(descriptor, instance)
    }

    override fun load(plugin: SurfPaperPlugin) {
        val state = stateOf(plugin)
        state.instance.set(plugin)
        val dispatchers = PluginDispatchers(plugin)
        state.dispatchers = dispatchers

        try {
            val packetListeners = createPluginPacketListeners(plugin)
            state.packetListeners = packetListeners

            val scope = surfCoroutineScope(
                plugin.name,
                state.descriptor.classLoader,
                Dispatchers.Default,
                PaperDispatchersElement(dispatchers),
            )
            val commands = createCommandRegistry(plugin.name, scope)
            state.commands = commands
            val pluginContext = contexts.start(state.descriptor, scope) { pluginContext ->
                pluginContext.registerBeanDefinition(
                    PLUGIN_INSTANCE_BEAN,
                    state.instance.instanceDefinition(plugin),
                )
                pluginContext.registerFallbackInstance(
                    PLUGIN_LOGGER_BEAN,
                    ComponentLogger::class.java,
                    plugin.componentLogger,
                )
                registerDispatchers(pluginContext, dispatchers, primary = true)
                CommandBeans.define(pluginContext, commands)
                registerPacketListeners(pluginContext, packetListeners)
                registerTaskScheduler(
                    pluginContext,
                    PaperSchedulers.GLOBAL_REGION,
                    dispatchers.main,
                )
            }
            runBlocking { dispatchers.lifecycle { pluginContext.load() } }
        } catch (exception: Throwable) {
            closePacketListeners(state)
            unregisterPacketLore(state)
            dispatchers.close()
            state.loadFailure = exception
            throw exception
        }
    }

    override fun enable(plugin: SurfPaperPlugin) {
        val state = stateOf(plugin)
        state.loadFailure?.let { failure ->
            throw IllegalStateException(
                "Plugin '${plugin.name}' failed to load and cannot be enabled",
                failure,
            )
        }
        val pluginContext = contextOf(plugin)
        val dispatchers = checkNotNull(state.dispatchers) {
            "Plugin '${plugin.name}' has no dispatchers"
        }
        val packetListeners = checkNotNull(state.packetListeners) {
            "Plugin '${plugin.name}' has no packet listeners"
        }
        val commands = checkNotNull(state.commands) {
            "Plugin '${plugin.name}' has no command registry"
        }

        for (context in pluginContext.beanContexts) {
            BukkitListenerBeans.register(context, plugin)
        }

        CommandApiCommandBeans.register(pluginContext.beanContexts)

        try {
            CommandBeans.register(pluginContext.beanContexts, commands)
            SurfEventHandlerBeans.register(pluginContext.beanContexts, state.surfEventListeners)
            registerPacketHandlerBeans(packetListeners, pluginContext.beanContexts)
            PlaceholderExpansionBeans.register(
                pluginContext.context,
                plugin,
                checkNotNull(placeholderHook()) { "surf-api's root context is not loaded" },
                state.placeholderExpansions,
            )

            runBlocking {
                dispatchers.lifecycle {
                    dispatchers.enable()
                    pluginContext.enable()
                }
            }
        } catch (exception: Throwable) {
            closeListeners(state)
            throw exception
        }

        commandRegistrar().publish(plugin.pluginMeta, commands)
    }

    override fun disable(plugin: SurfPaperPlugin) {
        val state = plugins[plugin.name]
        val dispatchers = state?.dispatchers

        try {
            if (state != null) {
                closeListeners(state)
            }

            contexts.find(plugin.name)
                ?.let { pluginContext -> runBlocking { disable(pluginContext, dispatchers) } }
        } finally {
            dispatchers?.close()

            try {
                // Bukkit listeners are unregistered by Paper itself when it disables the plugin.
                if (state != null) {
                    unregisterPlaceholderExpansions(state)
                }
            } finally {
                contexts.close(plugin.name)
                plugins.remove(plugin.name)
            }
        }
    }

    /**
     * Closes every plugin context that is still open, after rejecting the work its dispatchers
     * still hold; the plugins Paper disabled already closed theirs.
     *
     * Paper never disables a plugin that did not enable, such as one whose enable came after a
     * failure of surf-api's own or after the server began to stop.
     */
    fun closePlugins() {
        try {
            for (state in plugins.values) {
                closeListeners(state)

                runCatching { state.dispatchers?.run { beginDisable(); close() } }
                    .onFailure {
                        log.atSevere()
                            .withCause(it)
                            .log("Failed to close the dispatchers of %s", state.descriptor.name)
                    }
            }
        } finally {
            plugins.clear()
            contexts.closeAll()
        }
    }

    /**
     * Releases the work surf-api's own dispatchers still hold; the first step of surf-api's
     * disable phase, run inside [runRootPhase].
     */
    fun beginRootDisable(): Unit = rootDispatchers.beginDisable()

    /**
     * Runs the disable hooks of both root contexts, closes them and uninstalls the root context.
     */
    suspend fun shutdownRoot() {
        try {
            val packetListeners = rootPacketListeners

            if (packetListeners != null) {
                closePacketListeners(packetListeners, ROOT_OWNER)
            }

            root?.disable()
            rootBootstrap.disable()
        } finally {
            rootPacketListeners = null
            rootDispatchers.close()
            root?.close()
            rootBootstrap.close()
            root = null
            SurfContexts.uninstall()
        }
    }

    override fun coroutineScope(plugin: Plugin): CoroutineScope {
        return if (plugin === rootPlugin) rootScope else contextOf(plugin).coroutineScope
    }

    override fun dispatchers(plugin: Plugin): PaperDispatchers {
        return if (plugin === rootPlugin) {
            rootDispatchers
        } else {
            checkNotNull(plugins[plugin.name]?.dispatchers) {
                "Plugin '${plugin.name}' does not run on surf-api or has not loaded yet"
            }
        }
    }

    /**
     * Releases the plugin's held work, then runs its disable hooks, with work for the blocked
     * thread routed into the phase.
     */
    private suspend fun disable(pluginContext: PluginContext, dispatchers: PluginDispatchers?) {
        if (dispatchers == null) return pluginContext.disable()

        dispatchers.lifecycle {
            dispatchers.beginDisable()
            pluginContext.disable()
        }
    }

    private fun describe(
        bootstrapper: SurfPaperBootstrapper,
        context: BootstrapContext,
    ): PluginDescriptor {
        val type = bootstrapper.javaClass
        val meta = context.pluginMeta

        return PluginDescriptor(
            name = meta.name,
            classLoader = type.classLoader,
            source = Path.of(type.protectionDomain.codeSource.location.toURI()),
            basePackages = listOf(type.packageName),
            dependencies = meta.pluginDependencies + meta.pluginSoftDependencies,
            aliases = meta.providedPlugins,
            dataDirectory = context.dataDirectory,
        )
    }

    private fun createPluginPacketListeners(plugin: Plugin): OwnedPacketListeners {
        val registry = loadedRootContext().getBean<PacketHandlerRegistry>()

        return OwnedPacketListeners(
            name = "plugin '${plugin.name}'",
            registry = registry,
            discovery = PacketHandlerDiscovery(registry, rawPacketDirection = null),
        )
    }

    private fun registerRootPacketHandlers(root: SurfRootContext) {
        val registry = root.context.getBean<PacketHandlerRegistry>()
        val wrapping = root.context.getBean<PacketWrapping>()
        val listeners = OwnedPacketListeners(
            name = ROOT_OWNER,
            registry = registry,
            discovery = PacketHandlerDiscovery(
                registry,
                rawPacketDirection = wrapping::rawPacketDirection,
            ),
        )

        rootPacketListeners = listeners
        registerPacketHandlerBeans(listeners, listOf(root.context))
    }

    private fun registerPacketHandlerBeans(
        listeners: OwnedPacketListeners,
        contexts: List<ConfigurableApplicationContext>,
    ) {
        listeners.registerBeans(beansDeclaringMethodsAnnotated(contexts, PacketHandler::class.java))
    }

    /**
     * Stops the plugin's event bus listeners, packet handlers and packet lore handlers from
     * receiving anything, without throwing, so that the plugin's disable hooks and the other
     * plugins' phases still run.
     */
    private fun closeListeners(state: PaperPluginState) {
        unregisterEventHandlers(state)
        closePacketListeners(state)
        unregisterPacketLore(state)
    }

    private fun unregisterPacketLore(state: PaperPluginState) {
        val plugin = state.instance.instanceOrNull() ?: return
        val context = root?.context ?: return

        try {
            context.getBean<PacketLoreRegistry>().unregister(plugin)
        } catch (exception: Exception) {
            log.atSevere()
                .withCause(exception)
                .log("Failed to unregister the packet lore handlers of %s", state.descriptor.name)
        }
    }

    private fun unregisterEventHandlers(state: PaperPluginState) {
        try {
            SurfEventHandlerBeans.unregister(state.surfEventListeners)
        } catch (exception: Exception) {
            log.atSevere()
                .withCause(exception)
                .log("Failed to unregister the event handlers of %s", state.descriptor.name)
        } finally {
            state.surfEventListeners.clear()
        }
    }

    private fun closePacketListeners(state: PaperPluginState) {
        val listeners = state.packetListeners ?: return

        closePacketListeners(listeners, state.descriptor.name)
    }

    private fun closePacketListeners(listeners: OwnedPacketListeners, name: String) {
        try {
            if (listeners.closeAndDrain(PACKET_DRAIN_TIMEOUT)) return

            log.atWarning()
                .log(
                    "Packet handlers of %s were still running %s after they were closed",
                    name,
                    PACKET_DRAIN_TIMEOUT,
                )
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            logPacketCloseFailure(exception, name)
        } catch (exception: Exception) {
            logPacketCloseFailure(exception, name)
        }
    }

    private fun logPacketCloseFailure(exception: Exception, name: String) {
        log.atSevere()
            .withCause(exception)
            .log("Failed to close the packet handlers of %s", name)
    }

    private fun loadedRootContext(): AnnotationConfigApplicationContext {
        return checkNotNull(root?.context) { "surf-api's root context is not loaded" }
    }

    private fun unregisterPlaceholderExpansions(state: PaperPluginState) {
        val registration = state.placeholderExpansions

        try {
            val hook = placeholderHook()

            if (hook != null) {
                PlaceholderExpansionBeans.unregister(hook, registration)
            }
        } finally {
            val beanFactory = contexts.find(state.descriptor.name)?.context?.beanFactory

            if (beanFactory != null) {
                PlaceholderExpansionBeans.destroyCreatedInstances(beanFactory, registration)
            }
        }
    }

    private fun placeholderHook(): SurfPlaceholderHookImpl? {
        return root?.context?.getBean<SurfPlaceholderHookImpl>()
    }

    private fun commandRegistrar(): PaperCommandRegistrar {
        return loadedRootContext().getBean<PaperCommandRegistrar>()
    }

    private fun createCommandRegistry(
        owner: String,
        scope: CoroutineScope,
    ): OwnedCommandRegistry<CommandSender> {
        return OwnedCommandRegistry(
            owner = CommandOwner(owner, scope),
            senderType = CommandSender::class.java,
            labels = CommandLabels(),
        )
    }

    private fun attachedRootPlugin(): Plugin {
        return checkNotNull(rootPlugin) { "surf-api's plugin is not attached" }
    }

    private fun stateOf(plugin: SurfPaperPlugin): PaperPluginState {
        return checkNotNull(plugins[plugin.name]) {
            "Plugin '${plugin.name}' was not bootstrapped by surf-api. Its bootstrapper must extend " +
                "SurfPaperBootstrapper and must not have failed."
        }
    }

    /**
     * A fallback bean definition for surf-api's own plugin, so that a plugin context's own instance
     * wins whenever it injects [Plugin].
     */
    private fun rootPluginDefinition(): RootBeanDefinition {
        val plugin = attachedRootPlugin()

        return RootBeanDefinition(Plugin::class.java).apply {
            setInstanceSupplier { plugin }
            isFallback = true
            destroyMethodName = ""
        }
    }

    private fun contextOf(plugin: Plugin): PluginContext {
        return checkNotNull(contexts.find(plugin.name)) {
            "Plugin '${plugin.name}' does not run on surf-api or has not loaded yet"
        }
    }

    private companion object {
        const val BOOTSTRAP_CONTEXT_BEAN = "surfBootstrapContext"
        const val PLUGIN_PROXY_BEAN = "surfPlugin"
        const val PLUGIN_INSTANCE_BEAN = "surfPluginInstance"
        const val PLUGIN_LOGGER_BEAN = "surfPluginLogger"
        const val SERVER_BEAN = "surfBukkitServer"
        const val ROOT_PLUGIN_BEAN = "surfApiPlugin"
        const val DISPATCHERS_BEAN = "surfPaperDispatchers"
        const val PACKET_LISTENERS_BEAN = "surfPaperPacketListeners"
        const val ROOT_OWNER = "surf-api"
        val PACKET_DRAIN_TIMEOUT = 10.seconds

        /**
         * Registers [dispatchers] as the context's [PaperDispatchers] bean; a [primary] one wins
         * over the root context's.
         */
        fun registerDispatchers(
            context: AnnotationConfigApplicationContext,
            dispatchers: PaperDispatchers,
            primary: Boolean,
        ) {
            val definition = RootBeanDefinition(PaperDispatchers::class.java).apply {
                setInstanceSupplier { dispatchers }
                isPrimary = primary
            }
            context.registerBeanDefinition(DISPATCHERS_BEAN, definition)
        }

        /**
         * Registers [listeners] as the context's [SurfPaperPacketListeners] bean.
         */
        fun registerPacketListeners(
            context: AnnotationConfigApplicationContext,
            listeners: OwnedPacketListeners,
        ) {
            val definition = RootBeanDefinition(SurfPaperPacketListeners::class.java).apply {
                setInstanceSupplier { listeners }
                destroyMethodName = ""
            }
            context.registerBeanDefinition(PACKET_LISTENERS_BEAN, definition)
        }
    }
}

/**
 * What the runtime keeps per plugin between its phases.
 */
private class PaperPluginState(
    val descriptor: PluginDescriptor,
    val instance: PluginInstanceHolder,
) {
    @Volatile
    var loadFailure: Throwable? = null

    @Volatile
    var dispatchers: PluginDispatchers? = null

    @Volatile
    var packetListeners: OwnedPacketListeners? = null

    @Volatile
    var commands: OwnedCommandRegistry<CommandSender>? = null

    /**
     * The event bus listeners registered when the plugin was enabled and not yet unregistered;
     * touched only on the thread that runs the plugin's lifecycle phase.
     */
    val surfEventListeners = ArrayList<Any>()

    /**
     * The placeholder expansions registered when the plugin was enabled; touched only on the
     * main thread.
     */
    val placeholderExpansions = PlaceholderExpansionRegistration()
}
