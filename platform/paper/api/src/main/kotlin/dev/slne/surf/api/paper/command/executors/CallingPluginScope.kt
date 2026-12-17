package dev.slne.surf.api.paper.command.executors

import dev.jorel.commandapi.CommandAPI
import dev.slne.surf.api.paper.coroutine.PaperDispatchersElement
import dev.slne.surf.api.paper.plugin.SurfPaperPluginRuntime
import dev.slne.surf.api.shared.api.util.PublishedSurfApi
import kotlinx.coroutines.CoroutineScope
import org.bukkit.command.CommandSender
import org.bukkit.entity.Entity
import org.bukkit.plugin.Plugin
import org.bukkit.plugin.java.JavaPlugin
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

/**
 * Returns the scope that the suspending commands and arguments of the calling plugin run in: the
 * plugin's coroutine scope with its main dispatcher.
 *
 * A suspending executor on this scope runs on the dispatcher of its sender: the entity dispatcher
 * for an [Entity] sender, which on Folia and SurfCanvas is not the global region that the main
 * dispatcher runs on, and the main dispatcher for every other sender. The executor resumes on that
 * dispatcher after every suspension point. Once the entity is removed, for example when a player
 * quits, the next resumption cancels the executor. A scope passed to the executor explicitly is
 * used as it is.
 *
 * The calling plugin is the one that provides the first class on the stack outside surf-api's
 * command API and outside CommandAPI. It is determined right away, when a command is declared;
 * the scope itself is resolved on first use, when the plugin has loaded.
 *
 * Downstream code inlines calls to this function through the default arguments of the suspending
 * executor DSL, so its name and signature are part of surf-api's binary interface.
 *
 * @throws IllegalStateException if no plugin is on the stack
 */
@PublishedApi
@PublishedSurfApi
internal fun callingPluginCommandScope(): CoroutineScopeProvider {
    val plugin = callingPlugin()
    val scope by lazy {
        val runtime = SurfPaperPluginRuntime.get()
        CoroutineScope(
            runtime.coroutineScope(plugin).coroutineContext +
                runtime.dispatchers(plugin).main +
                SenderBoundExecutors(),
        )
    }

    return { scope }
}

/**
 * Returns the context a suspending executor of [sender] launches in.
 *
 * It holds the entity dispatcher of the plugin when this scope is the default scope of
 * [callingPluginCommandScope] and [sender] is an [Entity]; otherwise it is empty and the scope's
 * own dispatcher applies.
 *
 * The dispatcher becomes the interceptor of the whole executor coroutine. The coroutine resumes on
 * the entity's thread after every suspension point and is cancelled at the next resumption once
 * the entity is removed. Work that has to finish after the sender is gone runs in
 * `withContext(NonCancellable)` or on a dispatcher that is not bound to the entity.
 */
@PublishedApi
@PublishedSurfApi
internal fun CoroutineScope.commandExecutorContext(sender: CommandSender): CoroutineContext {
    if (sender !is Entity || coroutineContext[SenderBoundExecutors] == null) {
        return EmptyCoroutineContext
    }

    val dispatchers = coroutineContext[PaperDispatchersElement]?.dispatchers
        ?: return EmptyCoroutineContext

    return dispatchers.entity(sender)
}

/**
 * Marks the default scope of [callingPluginCommandScope], whose executors run on the thread that
 * owns their sender.
 */
internal class SenderBoundExecutors : AbstractCoroutineContextElement(Key) {

    companion object Key : CoroutineContext.Key<SenderBoundExecutors>
}

private fun callingPlugin(): Plugin {
    val commandApiPlugin = JavaPlugin.getProvidingPlugin(CommandAPI::class.java)

    return StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk { frames ->
        frames
            .map { it.declaringClass }
            .filter { !it.name.startsWith(COMMAND_API_PACKAGE) }
            .map { runCatching { JavaPlugin.getProvidingPlugin(it) }.getOrNull() }
            .filter { it != null && it != commandApiPlugin }
            .findFirst()
            .orElseThrow {
                IllegalStateException(
                    "No plugin declares this command: no plugin class is on the stack",
                )
            }
    }!!
}

/**
 * The package of surf-api's command API, whose frames belong to whichever plugin declares the
 * command.
 */
private const val COMMAND_API_PACKAGE = "dev.slne.surf.api.paper.command."
