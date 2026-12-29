package dev.slne.surf.api.velocity.server

import com.google.inject.Inject
import com.velocitypowered.api.event.PostOrder
import com.velocitypowered.api.event.Subscribe
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent
import com.velocitypowered.api.plugin.Dependency
import com.velocitypowered.api.plugin.Plugin
import com.velocitypowered.api.plugin.PluginContainer
import com.velocitypowered.api.plugin.annotation.DataDirectory
import com.velocitypowered.api.proxy.ProxyServer
import dev.slne.surf.api.command.impl.registration.CommandBeans
import dev.slne.surf.api.core.server.CoreInstance
import dev.slne.surf.api.nats.NatsPlatform
import dev.slne.surf.api.redis.RedisPlatform
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.spring.context.SurfRootContext
import dev.slne.surf.api.spring.context.surfCoroutineScope
import dev.slne.surf.api.velocity.api.metrics.Metrics
import dev.slne.surf.api.velocity.plugin.SurfVelocityPluginRuntime
import dev.slne.surf.api.velocity.server.command.velocityCommandLabels
import dev.slne.surf.api.velocity.server.command.velocityCommandRegistry
import dev.slne.surf.api.velocity.server.generated.BuildConfig
import dev.slne.surf.api.velocity.server.spring.VelocitySpringRuntime
import kotlinx.coroutines.*
import org.slf4j.Logger
import java.nio.file.Path

@Plugin(
    id = "surf-api-velocity",
    name = "Surf API Velocity",
    version = BuildConfig.VERSION,
    description = "The Surf API Velocity plugin.",
    authors = ["twisti", "SLNE Development Team"],
    dependencies = [
        Dependency(id = "packetevents"),
        Dependency(id = "commandapi"),
        Dependency(id = "luckperms"),
    ],
)
class VelocityMain @Inject constructor(
    val server: ProxyServer,
    val logger: Logger,
    val pluginContainer: PluginContainer,
    @param:DataDirectory val dataDirectory: Path,
    private val metricsFactory: Metrics.Factory,
) : CoreInstance() {

    lateinit var bstats: Metrics

    /**
     * surf-api's own coroutine scope. It runs the phase handlers of this class and the suspending
     * handlers of every listener that belongs to no surf plugin.
     */
    private val surfApiScope = surfCoroutineScope(
        "surf-api",
        VelocityMain::class.java.classLoader,
        Dispatchers.Default,
    )

    private val commandLabels = velocityCommandLabels()

    /**
     * The registry of surf-api's own commands of the DSL, a bean of the root context.
     */
    private val rootCommands = velocityCommandRegistry("surf-api", surfApiScope, commandLabels)

    /**
     * surf-api's root Spring context on this proxy, holding surf-api's own beans.
     */
    var root: SurfRootContext
        private set

    private var springRuntime: VelocitySpringRuntime

    init {
        instance = this

        if (!isVelocityCtdOrShutDownProxy(server, logger)) {
            runBlocking { parkUntilProcessExit() }
        }

        SuspendingEventHandler(server.eventManager, ::coroutineScopeOf).register()

        NatsPlatform.install(dataDirectory)
        RedisPlatform.install(
            dataDirectory,
            VelocityPluginNames { server.pluginManager.plugins }::nameOf,
        )

        runBlocking {
            val classLoader = VelocityMain::class.java.classLoader
            root = SurfRootContext.create(
                classLoader = classLoader,
                coroutineScope = surfApiScope,
                configure = { context ->
                    VelocitySpringRuntime.registerRootBeans(context, server, rootCommands)
                },
            )
            SurfContexts.install(root.context)
            root.load()

            springRuntime = VelocitySpringRuntime(
                server = server,
                rootContext = root.context,
                pluginsDirectory = dataDirectory.parent,
                commandLabels = commandLabels,
            )
            SurfVelocityPluginRuntime.install(springRuntime)

            bootstrap()
            onLoad()
        }
    }

    /**
     * The scope that runs the suspending event handlers of [listener]: its plugin's, or surf-api's
     * own if [listener] belongs to no surf plugin.
     */
    private fun coroutineScopeOf(listener: Any): CoroutineScope {
        return springRuntime.coroutineScopeOf(listener) ?: surfApiScope
    }

    /**
     * Enables surf-api, then the surf plugins in the order Velocity constructed them.
     *
     * Runs right after the [PostOrder.FIRST] handlers, where dependencies such as LuckPerms enable,
     * and before every other handler of the event, so that a surf plugin's `onEnable` hooks can use
     * its dependencies and a plugin's own `ProxyInitializeEvent` handler finds its beans enabled.
     * Velocity fires the event after every plugin is constructed, so every surf plugin has loaded
     * by now.
     *
     * A failure stops the proxy through [enableOrShutDownProxy] and leaves the handler suspended
     * through [parkUntilProcessExit]. Velocity waits for the event before it binds its port and
     * runs the remaining handlers, so the proxy never accepts a player; the shutdown it started
     * ends the process.
     */
    @Subscribe(priority = ENABLE_PRIORITY)
    suspend fun onProxyInitialization(unused: ProxyInitializeEvent) {
        val isEnabled = enableOrShutDownProxy(server, logger) {
            springRuntime.registerRootListeners(this)
            CommandBeans.register(listOf(root.context), rootCommands)
            root.enable()
            springRuntime.publishCommands(this, rootCommands)

            onEnable()

            springRuntime.enablePlugins()
        }
        if (!isEnabled) parkUntilProcessExit()

        runCatching { bstats = metricsFactory.make(this, BSTATS_PLUGIN_ID) }
            .onFailure { logger.warn("Failed to start bStats", it) }
    }

    /**
     * Disables the surf plugins in reverse order, then surf-api.
     *
     * Runs right before the [PostOrder.LAST] handlers, where dependencies such as LuckPerms shut
     * down, and after every other handler of the event, so that surf plugins can still use their
     * dependencies in `onDisable` and a plugin's own `ProxyShutdownEvent` handler still finds its
     * beans. The root context closes even when an earlier step fails.
     */
    @Subscribe(priority = DISABLE_PRIORITY)
    suspend fun onProxyShutdown(unused: ProxyShutdownEvent) {
        if (::bstats.isInitialized) {
            runCatching { bstats.shutdown() }.onFailure { logger.warn("Failed to stop bStats", it) }
        }

        try {
            try {
                springRuntime.disablePlugins()
            } finally {
                springRuntime.closePlugins()
                SurfVelocityPluginRuntime.uninstall()
            }

            onDisable()
        } finally {
            closeRoot()
        }
    }

    /**
     * Disables and closes the root context, then uninstalls it; each step runs even when the one
     * before it fails.
     */
    private suspend fun closeRoot() {
        try {
            root.disable()
        } finally {
            try {
                root.close()
            } finally {
                SurfContexts.uninstall()
            }
        }
    }

    companion object {
        private const val BSTATS_PLUGIN_ID = 29466

        /**
         * One below [PostOrder.FIRST], which Velocity maps to `Short.MAX_VALUE - 1`.
         */
        private const val ENABLE_PRIORITY: Short = (Short.MAX_VALUE - 2).toShort()

        /**
         * One above [PostOrder.LAST], which Velocity maps to `Short.MIN_VALUE + 1`.
         */
        private const val DISABLE_PRIORITY: Short = (Short.MIN_VALUE + 2).toShort()

        lateinit var instance: VelocityMain
    }
}

/**
 * Logs an error and shuts [server] down unless it is Velocity-CTD, which surf-api requires.
 *
 * Velocity-CTD registers the virtual plugin [VELOCITY_CTD_PLUGIN_ID] before it loads the plugins.
 * [ProxyServer.shutdown] runs on a thread of its own, so a caller that gets `false` must not
 * return: the proxy would go on to load the surf plugins and to bind its port.
 *
 * @return whether [server] is Velocity-CTD
 */
internal fun isVelocityCtdOrShutDownProxy(server: ProxyServer, logger: Logger): Boolean {
    if (server.pluginManager.isLoaded(VELOCITY_CTD_PLUGIN_ID)) return true

    val version = server.version
    logger.error(
        "surf-api requires Velocity-CTD, but this proxy runs ${version.name} ${version.version}; " +
            "shutting the proxy down. platform/velocity/VELOCITY-CTD.md in the surf-api " +
            "repository lists what surf-api needs it for.",
    )
    server.shutdown()

    return false
}

private const val VELOCITY_CTD_PLUGIN_ID = "velocityctd"

/**
 * Runs [enable] and shuts [server] down when it throws, so that the proxy never accepts players
 * while surf plugins are loaded but not enabled.
 *
 * Velocity logs an exception of an event handler and goes on, so without the shutdown the proxy
 * would open for players. [ProxyServer.shutdown] hands the shutdown to a thread of its own, so this
 * function returns without waiting for the `ProxyShutdownEvent` it triggers.
 *
 * @return whether [enable] completed
 */
internal suspend fun enableOrShutDownProxy(
    server: ProxyServer,
    logger: Logger,
    enable: suspend () -> Unit,
): Boolean {
    try {
        enable()
    } catch (exception: Throwable) {
        logger.error("surf-api failed to enable; shutting the proxy down", exception)
        server.shutdown()

        return false
    }

    return true
}

/**
 * Suspends the caller for good, so that a proxy that shuts down never binds its port.
 *
 * Velocity neither resumes the event of a suspended handler nor goes on past a plugin whose
 * constructor blocks. The suspension survives the cancellation of the caller's scope. The shutdown
 * that follows a failed enable cancels surf-api's scope, and a cancelled handler would resume the
 * `ProxyInitializeEvent`, which lets Velocity bind its port while the proxy shuts down.
 */
internal suspend fun parkUntilProcessExit(): Nothing {
    withContext(NonCancellable) { awaitCancellation() }
}

val plugin get() = VelocityMain.instance