package dev.slne.surf.api.minestom.coroutine

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import kotlinx.coroutines.*
import net.minestom.server.MinecraftServer

internal object MinestomScopeProvider {

    val scope: CoroutineScope
    val asyncScope: CoroutineScope
    val blockingScope: CoroutineScope

    init {
        val exceptionHandler = CoroutineExceptionHandler { context, throwable ->
            MinecraftServer.LOGGER.error("Coroutine exception in context: $context", throwable)
        }
        val rootScope = CoroutineScope(exceptionHandler)

        scope = rootScope + SupervisorJob() + MinestomDispatchers.Main
        asyncScope = rootScope + SupervisorJob() + Dispatchers.Default
        blockingScope = rootScope + SupervisorJob() + MinestomDispatchers.Blocking
    }
}

/**
 * Server-wide scope on [MinestomDispatchers.Main].
 *
 * It belongs to no plugin and is never cancelled, so work started here outlives the plugin that
 * started it. Plugins launch in their injected `CoroutineScope`.
 */
@InternalSurfApi
val minestomScope get() = MinestomScopeProvider.scope

/**
 * Server-wide scope on [Dispatchers.Default], the default of the suspending executors, suggestion
 * providers and parsers.
 *
 * It belongs to no plugin and is never cancelled, so work started here outlives the plugin that
 * started it. Plugins launch in their injected `CoroutineScope`.
 */
@InternalSurfApi
val minestomAsyncScope get() = MinestomScopeProvider.asyncScope

/**
 * Server-wide scope on [MinestomDispatchers.Blocking].
 *
 * It belongs to no plugin and is never cancelled, so work started here outlives the plugin that
 * started it. Plugins launch in their injected `CoroutineScope`.
 */
@InternalSurfApi
val minestomBlockingScope get() = MinestomScopeProvider.blockingScope
