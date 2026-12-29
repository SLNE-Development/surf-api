package dev.slne.surf.api.minestom.server.impl

import com.github.retrooper.packetevents.PacketEvents
import dev.slne.surf.api.command.impl.registration.CommandBeans
import dev.slne.surf.api.command.impl.registration.OwnedCommandRegistry
import dev.slne.surf.api.core.extensions.packetEvents
import dev.slne.surf.api.core.server.packet.NoopPacketEvents
import dev.slne.surf.api.minestom.command.MinestomCommandRegistry
import dev.slne.surf.api.minestom.extension.GlobalEventHandler
import dev.slne.surf.api.minestom.extension.SchedulerManager
import dev.slne.surf.api.minestom.permission.MinestomPermissions
import dev.slne.surf.api.minestom.player.PlayerLimit
import dev.slne.surf.api.minestom.server.SurfMinestomFeature
import dev.slne.surf.api.minestom.server.SurfMinestomServer
import dev.slne.surf.api.minestom.server.SurfMinestomServerBuilder
import dev.slne.surf.api.minestom.server.exitFlushingLogs
import dev.slne.surf.api.minestom.server.impl.SurfMinestomRuntime.Companion.isShutdownHookInstalled
import dev.slne.surf.api.minestom.server.impl.command.MinestomCommandAPIService
import dev.slne.surf.api.minestom.server.impl.command.SignedCommandArguments
import dev.slne.surf.api.minestom.server.impl.command.surf.MinestomCommandRegistrar
import dev.slne.surf.api.minestom.server.impl.configuration.ConfigurationPhase
import dev.slne.surf.api.minestom.server.impl.dialog.DialogCallbackListener
import dev.slne.surf.api.minestom.server.impl.mixin.SurfMixinAgent
import dev.slne.surf.api.minestom.server.impl.performance.EntityTickFilter
import dev.slne.surf.api.minestom.server.impl.player.PlayerEvents
import dev.slne.surf.api.minestom.server.impl.player.PlayerFlightListener
import dev.slne.surf.api.minestom.server.impl.player.SurfPlayerProviders
import dev.slne.surf.api.nats.NatsPlatform
import dev.slne.surf.api.redis.RedisPlatform
import dev.slne.surf.api.spring.SurfContexts
import dev.slne.surf.api.spring.context.SurfRootContext
import dev.slne.surf.api.spring.context.surfCoroutineScope
import dev.slne.surf.api.spring.util.FailureCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import net.minestom.server.MinecraftServer
import net.minestom.server.command.CommandSender
import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import net.minestom.server.property.ServerProperties
import net.minestom.server.thread.TickSchedulerThread
import net.minestom.server.thread.TickThread
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Lifecycle of the surf api on a Minestom server; at most one runtime exists per JVM.
 *
 * [start] loads and enables synchronously: it installs the surf listeners and services, calls
 * `load` on each feature in `loadPriority` order and then `enable` in the same order, so every
 * feature and plugin is ready before the server accepts players. A failing [start] rolls back what
 * it installed with the same teardown as [shutdown] and rethrows the failure.
 *
 * [shutdown] is idempotent and calls `disable` on every loaded feature in reverse order. A teardown
 * step that throws is logged and does not skip the following steps. Startup and teardown hold
 * [lifecycleLock]: a shutdown requested by another thread while the api starts waits for the
 * startup, which then fails and rolls back. A shutdown from the starting thread itself, e.g. from a
 * feature's `enable`, is refused, since the startup would continue on a torn down api.
 *
 * [stop] stops the whole server once and runs the registered shutdown actions afterwards.
 */
internal class SurfMinestomRuntime private constructor(
    private val builder: SurfMinestomServerBuilder,
) : SurfMinestomServer {
    override val eventNode: EventNode<Event> = EventNode.all(builder.eventNodeName)
    override val features: Collection<SurfMinestomFeature> = builder.features.values.sortedBy(
        SurfMinestomFeature::loadPriority,
    )

    private val instance = SurfMinestomInstance()
    private val commandApi = MinestomCommandAPIService()

    /**
     * The commands of the DSL; set in [load].
     */
    private lateinit var commandRegistrar: MinestomCommandRegistrar

    /**
     * The command registry of surf-api's root context; set in [load].
     */
    private lateinit var rootCommands: OwnedCommandRegistry<CommandSender>

    override val commands: MinestomCommandRegistry
        get() = commandRegistrar.serverCommands

    private val loaded = mutableListOf<SurfMinestomFeature>()

    private val running = AtomicBoolean(false)

    private var packetEventsPrepared = false

    /**
     * surf-api's root Spring context on this server, holding surf-api's own beans; set in [load].
     */
    @Volatile
    private var root: SurfRootContext? = null

    private val lifecycleLock = ReentrantLock()

    private val shutdownRequested = AtomicBoolean(false)

    @Volatile
    private var startingThread: Thread? = null

    private val stopping = AtomicBoolean(false)

    /**
     * Completed once [stop] has finished, whether or not a step failed.
     */
    private val stopped = CompletableFuture<Unit>()

    @Volatile
    private var stoppingThread: Thread? = null

    override fun feature(id: String): SurfMinestomFeature? = builder.features[id]

    private fun load() {
        SurfPlayerProviders.install(builder.playerFactory)

        if (builder.recommendedServerProperties) {
            RecommendedServerProperties.apply()
        }

        preparePacketEvents()
        NatsPlatform.install(SURF_API_DATA_DIRECTORY)
        RedisPlatform.install(SURF_API_DATA_DIRECTORY)

        runBlocking {
            val classLoader = SurfMinestomRuntime::class.java.classLoader
            val scope = surfCoroutineScope("surf-api", classLoader, Dispatchers.Default)
            commandRegistrar = MinestomCommandRegistrar(scope)
            rootCommands = commandRegistrar.registryFor("surf-api", scope)

            val root = SurfRootContext.create(classLoader, scope) { context ->
                context.beanFactory.registerSingleton(SERVER_BEAN, this@SurfMinestomRuntime)
                context.beanFactory.registerSingleton(COMMANDS_BEAN, commandRegistrar)
                CommandBeans.define(context, rootCommands)
            }
            this@SurfMinestomRuntime.root = root
            SurfContexts.install(root.context)
            root.load()

            instance.bootstrap()
            instance.onLoad()
        }

        GlobalEventHandler.addChild(eventNode)

        DialogCallbackListener.register(eventNode)
        PlayerFlightListener.install()
        PlayerLimit.instance.maxPlayers = builder.maxPlayers
        EntityTickFilter.configure(builder.disabledEntityTicks)
        PlayerEvents.install(eventNode, configurationPhase = builder.configurationPhase != null)
        commandApi.start(eventNode, commandRegistrar)

        builder.configurationPhase?.let { phase ->
            ConfigurationPhase.install(
                phase.build(),
                eventNode,
            )
        }

        for (registrar in builder.registrars) {
            registrar.register(eventNode)
        }

        for (feature in features) {
            LOGGER.info("Loading feature {}", feature.id)
            feature.load(this)
            loaded += feature
        }

        // Installed after the features, so the server's provider takes precedence over one a
        // feature installed
        builder.permissionProvider?.let { provider ->
            MinestomPermissions.installProvider(provider)
        }
        running.set(true)

        SchedulerManager.buildShutdownTask(::shutdown)

        enable()
    }

    private fun enable() {
        runBlocking {
            val root = checkNotNull(root) { "surf-api's root context is not loaded" }
            CommandBeans.register(listOf(root.context), rootCommands)
            root.enable()
            commandRegistrar.publish(rootCommands)

            instance.onEnable()
        }
        reportFailedMixins()

        for (feature in features) {
            LOGGER.info("Enabling feature {}", feature.id)
            feature.enable(this)
        }
    }

    override fun shutdown() {
        checkNotStarting()
        shutdownRequested.set(true)

        lifecycleLock.withLock {
            if (!running.compareAndSet(true, false)) return

            teardown()
        }
    }

    override fun stop() {
        checkNotTickThread()
        checkNotStarting()

        if (!stopping.compareAndSet(false, true)) {
            if (Thread.currentThread() !== stoppingThread) {
                stopped.join()
            }

            return
        }

        stoppingThread = Thread.currentThread()

        try {
            // Minestom runs the shutdown of the api as one of its shutdown tasks, before it closes
            // the connections
            try {
                if (MinecraftServer.isStarted()) {
                    MinecraftServer.stopCleanly()
                }
            } catch (failure: Throwable) {
                LOGGER.error("Failed to stop the Minestom server cleanly", failure)
            }

            // Covers a server that never started, and a Minestom stop whose earlier shutdown tasks
            // threw before they reached the api
            shutdown()

            for (action in builder.shutdownActions) {
                try {
                    action()
                } catch (failure: Throwable) {
                    LOGGER.error("A shutdown action failed", failure)
                }
            }
        } finally {
            stopped.complete(Unit)
        }
    }

    override fun exit(status: Int) {
        Thread(
            {
                try {
                    exitFlushingLogs(status)
                } catch (refused: IllegalStateException) {
                    LOGGER.warn("Not exiting: {}", refused.message)
                }
            },
            "surf-minestom-exit",
        ).apply { isDaemon = false }.start()
    }

    private fun checkNotStarting() {
        check(Thread.currentThread() !== startingThread) {
            "The surf api cannot be shut down while it starts; throw from load or enable to fail the start instead"
        }
    }

    /**
     * Refuses to terminate the JVM from code the lifecycle of this runtime runs on the calling
     * thread: the start, a teardown (a `disable`) or a stop (a shutdown action). The shutdown hook
     * of the surf api would wait for that code, which waits for the termination.
     */
    private fun checkNotInLifecycle() {
        val thread = Thread.currentThread()
        check(
            !lifecycleLock.isHeldByCurrentThread && (thread !== stoppingThread || stopped.isDone),
        ) {
            "The JVM cannot be terminated from code the start or the stop of the surf api runs, e.g. a " +
                "disable or a shutdown action; call exit() on a server reference captured before"
        }
    }

    /**
     * Stops the server when the JVM shuts down, so that the plugins, the features and the shutdown
     * actions also stop on a signal. Installed once the start succeeded; tests do not get one.
     *
     * The hook stays registered after [shutdown]: [stop] then still runs the shutdown actions. It
     * flushes the logs once [stop] returned or failed and sets [isShutdownHookInstalled], so that
     * [exitFlushingLogs] leaves the flushing to it. Other application shutdown hooks run
     * concurrently and may log after the flush.
     */
    private fun installShutdownHook() {
        if (ServerProperties.INSIDE_TEST.get()) return

        if (ServerProperties.SHUTDOWN_ON_SIGNAL.get()) {
            LOGGER.warn(
                "Minestom stops the server from a shutdown hook of its own, which runs concurrently " +
                    "with the one of the surf api; start the server from the jar built by the surf " +
                    "Gradle plugin, or set -Dminestom.shutdown-on-signal=false",
            )
        }

        Runtime.getRuntime().addShutdownHook(
            Thread(
                {
                    try {
                        stop()
                    } finally {
                        LogFlush.flush()
                    }
                },
                "surf-minestom-shutdown",
            ),
        )
        isShutdownHookInstalled = true
    }

    /**
     * Undoes everything [load] installed and releases [current].
     *
     * Every step is a no-op for an install step that never ran, so this also rolls back a partial
     * [load]. A failing step is logged and does not skip the following ones.
     *
     * @return the first step failure with the later ones attached as suppressed exceptions, or
     * `null` when every step succeeded
     */
    private fun teardown(): Throwable? {
        running.set(false)

        val failures = FailureCollector()
        fun step(name: String, action: () -> Unit) {
            try {
                action()
            } catch (stepFailure: Throwable) {
                LOGGER.error("Failed to {} while shutting down the surf api", name, stepFailure)
                failures.add(stepFailure)
            }
        }

        try {
            val toDisable = loaded.toList()
            loaded.clear()

            for (feature in toDisable.asReversed()) {
                step("disable feature ${feature.id}") { feature.disable(this) }
            }

            if (builder.configurationPhase != null) {
                step("uninstall the configuration phase") { ConfigurationPhase.uninstall() }
            }

            step("stop the command api") { commandApi.stop() }
            step("uninstall the flight listener") { PlayerFlightListener.uninstall() }
            step("reset the entity tick filter") { EntityTickFilter.configure(emptySet()) }
            step("uninstall the player events") { PlayerEvents.uninstall() }
            step("reset the player provider") { SurfPlayerProviders.uninstall() }
            step("remove the event node") { GlobalEventHandler.removeChild(eventNode) }

            if (packetEventsPrepared) {
                step("disable the core instance") { runBlocking { instance.onDisable() } }
                step("terminate packetevents") { packetEvents.terminate() }
            }

            step("reset the permission provider") { MinestomPermissions.installProvider(null) }
            step("reset the unsigned argument factory") {
                SignedCommandArguments.resetUnsignedFactory()
            }

            root?.let { root ->
                step("disable the root context") { runBlocking { root.disable() } }
                step("close the root context") { root.close() }
            }
            root = null
            step("uninstall the root context") { SurfContexts.uninstall() }
        } finally {
            current.compareAndSet(this, null)
        }

        return failures.first
    }

    private fun preparePacketEvents() {
        PacketEvents.setAPI(NoopPacketEvents())
        packetEventsPrepared = true
        packetEvents.load()
        packetEvents.init()
    }

    private fun reportFailedMixins() {
        if (!SurfMixinAgent.isInstalled()) return

        val failed = SurfMixinAgent.failedTransformations()

        if (failed.isNotEmpty()) {
            LOGGER.error(
                "Mixins failed to apply to {}, the surf api does not work correctly",
                failed,
            )
        }
    }

    companion object {
        private val LOGGER = ComponentLogger.logger()

        /**
         * surf-api's own data folder on a Minestom server, `surf-api` inside the plugins directory
         * next to the plugins' folders.
         */
        private val SURF_API_DATA_DIRECTORY: Path = PluginsDirectory.dataFolder("surf-api")

        private const val SERVER_BEAN = "surfMinestomServer"
        private const val COMMANDS_BEAN = "surfMinestomCommands"

        /**
         * Fails startup when Mixin is not installed or a class failed to transform, since the
         * CommandAPI, the configuration phase and the performance fixes depend on the mixins.
         * Only tests ([ServerProperties.INSIDE_TEST]) may run without Mixin. Detects transformation
         * failures that happened before the call.
         */
        private fun checkMixins() {
            if (!SurfMixinAgent.isInstalled()) {
                check(ServerProperties.INSIDE_TEST.get()) {
                    "Mixin is not installed; start the server from the jar built by the surf Gradle plugin"
                }
                LOGGER.warn("Mixin is not installed, the surf mixins do not apply")

                return
            }

            val failed = SurfMixinAgent.failedTransformations()
            check(failed.isEmpty()) { "Mixins failed to apply to $failed, see the log above" }
        }

        private val current = AtomicReference<SurfMinestomRuntime?>()

        /**
         * The runtime whose start succeeded last. Kept after [shutdown], so that a later exit still
         * runs its shutdown actions.
         */
        @Volatile
        private var lastStarted: SurfMinestomRuntime? = null

        /**
         * The first requested exit, whose status every later exit request terminates with.
         */
        private val exitRequest = AtomicReference<ExitRequest?>()

        private class ExitRequest(val status: Int)

        /**
         * Whether the JVM shutdown hook of the surf api is installed, which flushes the logs after
         * it stopped the server. Stays set: the hook outlives [shutdown].
         */
        @Volatile
        private var isShutdownHookInstalled: Boolean = false

        fun current(): SurfMinestomServer {
            return checkNotNull(current.get()) {
                "The surf api has not been started yet, call surfMinestomServer { } first"
            }
        }

        /**
         * Implements [exitFlushingLogs].
         */
        fun exitProcess(status: Int): Nothing {
            checkNotTickThread()
            current.get()?.checkNotInLifecycle()
            lastStarted?.checkNotInLifecycle()
            check(!isJvmShuttingDown()) { "The JVM is already shutting down" }

            exitRequest.compareAndSet(null, ExitRequest(status))

            // A JVM whose last non-daemon thread ends runs its hooks and exits with status 0, so a
            // daemon caller, e.g. the console, hands the termination to a non-daemon thread
            if (!Thread.currentThread().isDaemon) {
                terminate()
            }

            val terminator = Thread(::terminate, "surf-minestom-exit").apply { isDaemon = false }
            terminator.start()
            terminator.join()
            error("The JVM was not terminated")
        }

        private fun terminate(): Nothing {
            // Waits for a start in progress, so that the server it starts is stopped as well
            current.get()?.lifecycleLock?.withLock {}

            try {
                lastStarted?.stop()
            } catch (failure: Throwable) {
                LOGGER.error("Failed to stop the server before exiting", failure)
            }

            if (!isShutdownHookInstalled) {
                LogFlush.flush()
            }

            kotlin.system.exitProcess(checkNotNull(exitRequest.get()).status)
        }

        private fun checkNotTickThread() {
            val thread = Thread.currentThread()
            check(thread !is TickThread && thread !is TickSchedulerThread) {
                "The server cannot be stopped from the tick thread ${thread.name}, which would stay " +
                    "blocked until the plugins and Minestom are stopped; use SurfMinestomServer.exit() " +
                    "or another thread"
            }
        }

        /**
         * Whether the JVM runs its shutdown hooks, during which System.exit blocks forever.
         */
        private fun isJvmShuttingDown(): Boolean {
            val probe = Thread {}

            return try {
                Runtime.getRuntime().addShutdownHook(probe)
                Runtime.getRuntime().removeShutdownHook(probe)
                false
            } catch (_: IllegalStateException) {
                true
            }
        }

        fun start(builder: SurfMinestomServerBuilder): SurfMinestomServer {
            checkNotNull(MinecraftServer.process()) {
                "The surf api needs an initialized server, call MinecraftServer.init() first"
            }

            checkMixins()

            val runtime = SurfMinestomRuntime(builder)
            check(current.compareAndSet(null, runtime)) { "The surf api is already running" }

            runtime.lifecycleLock.withLock {
                runtime.startingThread = Thread.currentThread()

                try {
                    runtime.load()

                    // Requested by another thread, which waits for the lock and then finds the api
                    // torn down
                    check(!runtime.shutdownRequested.get()) {
                        "The surf api was shut down while it started"
                    }
                } catch (failure: Throwable) {
                    runtime.teardown()?.let(failure::addSuppressed)
                    current.compareAndSet(runtime, null)
                    throw failure
                } finally {
                    runtime.startingThread = null
                }
            }

            runtime.installShutdownHook()
            lastStarted = runtime

            return runtime
        }
    }
}
