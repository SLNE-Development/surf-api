package dev.slne.surf.api.minestom.plugin

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ThreadContextElement
import kotlinx.coroutines.asContextElement
import net.kyori.adventure.text.logger.slf4j.ComponentLogger
import net.minestom.server.event.Event
import net.minestom.server.event.EventNode
import java.nio.file.Path

/**
 * The main class of a plugin the server loads from its `plugins` directory.
 *
 * The class itself carries no logic: surf-api builds a Spring context for the plugin and runs the
 * [SurfLifecycle] hooks of its beans. The plugin instance is a bean of that context and can be
 * injected by its concrete type.
 *
 * ```
 * class ExamplePlugin : SurfMinestomPlugin()
 *
 * @Service
 * class Greeter(private val plugin: ExamplePlugin) : SurfLifecycle {
 *     override suspend fun onEnable() {
 *         plugin.eventNode.addListener<PlayerJoinEvent> { it.player.sendMessage(text("Hello!")) }
 *     }
 * }
 * ```
 *
 * The class needs a constructor without parameters, or has to be an `object`. It is named as
 * `main` in the plugin's `minestom-plugin.json`. Component scanning starts at its package and reads
 * only the plugin's own jar, or, for a plugin shaded into the server, every class under that
 * package.
 *
 * In the plugin's enable phase, before the `onEnable` hooks run, beans of type [EventNode] are
 * added as children of [eventNode], and the plugin's commands are registered: command beans of the
 * command DSL, which are offered once the enable succeeded, beans of type `CommandAPICommand` or
 * `CommandTree`, and `CommandRegistrar` beans. Listeners registered on [eventNode], coroutines
 * launched in [scope] and CommandAPI commands registered while a hook runs, or from within
 * [scope], belong to the plugin. They are removed or, for coroutines, cancelled once the plugin is
 * disabled.
 *
 * The hooks run blocking: `onLoad` and then `onEnable` while the server starts, before it accepts
 * players, and `onDisable` during shutdown. They must not wait for work dispatched to
 * `MinestomDispatchers.Main` or to an entity scheduler, because that work only runs on a tick: the
 * server does not tick yet while it starts and no longer ticks while it stops. Such work is
 * launched in [scope] instead.
 */
abstract class SurfMinestomPlugin {
    private val context: Context? = pendingContext.get()?.invoke(this)

    private val requireContext: Context
        get() = checkNotNull(context) {
            "${javaClass.name} has not been initialized by the server yet"
        }

    /**
     * What the plugin's `minestom-plugin.json` says about it.
     */
    val meta: PluginMeta get() = requireContext.meta

    /**
     * The plugin's own event node; removed with all its listeners when the plugin is disabled.
     */
    val eventNode: EventNode<Event> get() = requireContext.eventNode

    /**
     * The plugin's own directory, `plugins/<id>`, for its configuration and data.
     */
    val dataDirectory: Path get() = requireContext.dataDirectory

    val logger: ComponentLogger get() = requireContext.logger

    /**
     * A scope for the plugin's coroutines; cancelled when the plugin is disabled.
     */
    val scope: CoroutineScope get() = requireContext.scope

    override fun toString(): String {
        return context?.let { "${it.meta.name} ${it.meta.version}" } ?: javaClass.name
    }

    /**
     * What the server hands a plugin when creating it.
     */
    @InternalSurfApi
    class Context(
        val meta: PluginMeta,
        val eventNode: EventNode<Event>,
        val dataDirectory: Path,
        val logger: ComponentLogger,
        val scope: CoroutineScope,
    )

    companion object {
        private val current = ThreadLocal<SurfMinestomPlugin?>()
        private val pendingContext = ThreadLocal<((SurfMinestomPlugin) -> Context)?>()

        /**
         * Runs [block], during which every plugin constructed on this thread gets its context from
         * [context] right away, before its own properties are initialized.
         */
        @InternalSurfApi
        fun <T> constructing(context: (SurfMinestomPlugin) -> Context, block: () -> T): T {
            val previous = pendingContext.get()
            pendingContext.set(context)

            try {
                return block()
            } finally {
                pendingContext.set(previous)
            }
        }

        /**
         * The plugin whose code is running on this thread, or `null` when it is not a plugin's.
         *
         * Known while a lifecycle function runs and within the plugin's [scope].
         */
        @InternalSurfApi
        fun current(): SurfMinestomPlugin? = current.get()

        /**
         * A coroutine context element that makes [plugin] the [current] one.
         */
        @InternalSurfApi
        fun contextElement(plugin: SurfMinestomPlugin): ThreadContextElement<SurfMinestomPlugin?> {
            return current.asContextElement(plugin)
        }
    }
}
