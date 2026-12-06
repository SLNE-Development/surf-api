package dev.slne.surf.api.velocity.server

import com.google.common.reflect.TypeToken
import com.velocitypowered.api.event.EventManager
import com.velocitypowered.api.event.EventTask
import com.velocitypowered.proxy.event.VelocityEventManager
import dev.slne.surf.api.common.invoker.InvokerMethods
import dev.slne.surf.api.reflection.reflectionProxy
import dev.slne.surf.api.velocity.server.reflection.CustomHandlerAdapterProxy
import dev.slne.surf.api.velocity.server.reflection.VelocityEventManagerProxy
import kotlinx.coroutines.*
import java.lang.invoke.MethodHandles
import java.util.function.BiFunction

/**
 * Lets Velocity call `suspend` `@Subscribe` methods.
 *
 * A handler runs in the scope [scopeOf] returns for its listener, see [suspendingEventTask].
 *
 * @param scopeOf the scope that runs the suspending handlers of a listener; called for every
 * event with the listener instance
 */
class SuspendingEventHandler(
    private val eventManager: EventManager,
    private val scopeOf: (listener: Any) -> CoroutineScope,
) {

    fun register() {
        registerValidationAdapter()
    }

    private fun registerValidationAdapter() {
        require(eventManager is VelocityEventManager) { "Only VelocityEventManager is supported" }

        val handler = reflectionProxy<CustomHandlerAdapterProxy>().create(
            "surf_api_suspending_event_handler",
            InvokerMethods::isSuspendFunction,
            { method, errors ->
                if (method.parameterCount != 2) {
                    val eventParameters = method.parameterCount - 1
                    errors += "Expected exactly one event parameter, got $eventParameters."
                }
            },
            object : TypeToken<suspend (Any, Any) -> Unit>() {},
            { function ->
                BiFunction { listener, event ->
                    suspendingEventTask(scopeOf(listener)) {
                        function(listener, event)
                    }
                }
            },
            lookup,
        )

        reflectionProxy<VelocityEventManagerProxy>().handlerAdapters(eventManager).add(handler)
    }

    companion object {
        private val lookup = MethodHandles.lookup()
    }
}

/**
 * Creates the [EventTask] that runs [handler] as a child of [scope].
 *
 * The handler takes the dispatcher of [scope], so it resumes there after it suspended on another
 * thread, and it is cancelled with [scope].
 *
 * Velocity resumes the event exactly once, when the handler ends. A handler that the cancellation
 * of [scope] ends, or that never starts because [scope] is already cancelled, resumes the event
 * normally. Any other failure, including a `CancellationException` that the handler throws while
 * [scope] is active, resumes it with the exception, which Velocity logs; the handler does not
 * cancel [scope] if that has a `SupervisorJob`.
 */
internal fun suspendingEventTask(scope: CoroutineScope, handler: suspend () -> Unit): EventTask {
    return EventTask.withContinuation { continuation ->
        val execution = scope.async { runHandler(handler) }

        execution.invokeOnCompletion { cause ->
            if (cause == null || cause is CancellationException) {
                continuation.resume()
            } else {
                continuation.resumeWithException(cause)
            }
        }
    }
}

/**
 * Runs [handler] and turns a `CancellationException` that does not stem from the cancellation of
 * the calling coroutine, such as a `TimeoutCancellationException` the handler leaves uncaught,
 * into an [IllegalStateException], so that it reaches Velocity as a failure.
 */
private suspend fun runHandler(handler: suspend () -> Unit) {
    try {
        handler()
    } catch (exception: CancellationException) {
        currentCoroutineContext().ensureActive()

        throw IllegalStateException("The event handler cancelled itself", exception)
    }
}
