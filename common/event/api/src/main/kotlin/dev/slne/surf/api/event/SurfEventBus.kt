package dev.slne.surf.api.event

import dev.slne.surf.api.shared.api.util.InternalSurfApi
import dev.slne.surf.api.spring.SurfApiBean
import dev.slne.surf.api.spring.surfBean
import org.jetbrains.annotations.ApiStatus

/**
 * Central event bus for cross-plugin event dispatching.
 *
 * Listeners register plain objects whose methods are annotated with [SurfEventHandler].
 * Events must extend either [SurfSyncEvent] (called on the calling thread) or
 * [SurfAsyncEvent] (called inside a coroutine scope).
 *
 * ## Polymorphic dispatch
 *
 * Handler matching is type-hierarchy-aware: a handler declared for event type `A` will
 * also be invoked when a subtype `B : A` is dispatched. This mirrors standard
 * `instanceof`/`isAssignableFrom` semantics. For example:
 *
 * ```kotlin
 * // Given:
 * open class BaseEvent : SurfAsyncEvent()
 * class SpecificEvent : BaseEvent()
 *
 * // A handler for BaseEvent is triggered by both BaseEvent and SpecificEvent:
 * @SurfEventHandler
 * suspend fun onBase(event: BaseEvent) { /* called for SpecificEvent too */ }
 *
 * @SurfEventHandler
 * suspend fun onSpecific(event: SpecificEvent) { /* only called for SpecificEvent */ }
 * ```
 *
 * When `SpecificEvent` is dispatched both handlers are invoked (in priority order).
 * When `BaseEvent` is dispatched only `onBase` is invoked.
 */
@ApiStatus.NonExtendable
@SurfApiBean
interface SurfEventBus {

    /**
     * Registers all [SurfEventHandler]-annotated methods on [listener] with this bus.
     */
    fun registerListeners(listener: Any)

    /**
     * Removes all handlers previously registered for [listener].
     *
     * Only objects passed to [registerListeners] have handlers to remove. Handlers registered
     * through [registerHandler], [registerAsyncHandler], [on] or [onAsync] are removed through
     * their [SurfEventSubscription].
     */
    fun unregisterListeners(listener: Any)

    /**
     * Dispatches [event] to every registered handler in priority order and
     * suspends until all of them have completed.
     *
     * Handlers are invoked sequentially. A handler that throws does not stop
     * other handlers from running – the throwable is logged and dispatching
     * continues.
     *
     * For [SurfCancellableEvent]s, handlers marked with
     * [SurfEventHandler.ignoreCancelled] may be skipped after cancellation,
     * except handlers with MONITOR priority, which are
     * always invoked.
     *
     * @return the same [event] instance, for fluent chaining.
     */
    suspend fun callAsync(event: SurfAsyncEvent): SurfAsyncEvent

    /**
     * Dispatches [event] to every registered handler in priority order on the
     * calling thread.
     *
     * Handlers are invoked sequentially. A handler that throws does not stop
     * other handlers from running – the throwable is logged and dispatching
     * continues.
     *
     * For [SurfCancellableEvent]s, handlers marked with
     * [SurfEventHandler.ignoreCancelled] may be skipped after cancellation,
     * except handlers with MONITOR priority, which are
     * always invoked.
     *
     * @return the same [event] instance, for fluent chaining.
     */
    fun callSync(event: SurfSyncEvent): SurfSyncEvent

    /**
     * Registers a typed sync [handler] lambda for events of [eventClass].
     *
     * The handler is invoked for every dispatched event whose runtime type is
     * [eventClass] **or any subclass thereof** (polymorphic dispatch).
     *
     * If [ignoreCancelled] is `true`, the handler is skipped once a
     * [SurfCancellableEvent] has been cancelled. Handlers with
     * MONITOR priority are always called.
     *
     * @return the subscription that removes exactly this handler
     */
    fun <T : SurfSyncEvent> registerHandler(
        eventClass: Class<T>,
        priority: SurfEventPriority = SurfEventPriority.NORMAL,
        ignoreCancelled: Boolean = true,
        handler: (T) -> Unit,
    ): SurfEventSubscription

    /**
     * Registers a typed suspend [handler] lambda for events of [eventClass].
     *
     * The handler is invoked for every dispatched event whose runtime type is
     * [eventClass] **or any subclass thereof** (polymorphic dispatch).
     *
     * If [ignoreCancelled] is `true`, the handler is skipped once a
     * [SurfCancellableEvent] has been cancelled. Handlers with
     * MONITOR priority are always called.
     *
     * @return the subscription that removes exactly this handler
     */
    fun <T : SurfAsyncEvent> registerAsyncHandler(
        eventClass: Class<T>,
        priority: SurfEventPriority = SurfEventPriority.NORMAL,
        ignoreCancelled: Boolean = true,
        handler: suspend (T) -> Unit,
    ): SurfEventSubscription

    companion object {
        /**
         * The [SurfEventBus] bean of surf-api's installed root context.
         *
         * @throws IllegalStateException if no root context is installed and no bus was read before
         */
        @InternalSurfApi
        val instance by surfBean<SurfEventBus>()
    }
}

/**
 * Registers an inline handler for [SurfSyncEvent]s of type [T] without
 * requiring a dedicated listener class.
 *
 * Example:
 * ```
 * // eventBus is an injected SurfEventBus
 * val subscription = eventBus.on<MySyncEvent> { event -> ... }
 * // later
 * subscription.unsubscribe()
 * ```
 * If [ignoreCancelled] is `true`, the handler is skipped once a
 * [SurfCancellableEvent] has been cancelled. Handlers with
 * MONITOR priority are always called.
 *
 * @return the subscription that removes exactly this handler
 */
inline fun <reified T : SurfSyncEvent> SurfEventBus.on(
    priority: SurfEventPriority = SurfEventPriority.NORMAL,
    ignoreCancelled: Boolean = true,
    crossinline handler: (T) -> Unit,
): SurfEventSubscription {
    return registerHandler(T::class.java, priority, ignoreCancelled) { event ->
        handler(event)
    }
}

/**
 * Registers an inline `suspend` handler for [SurfAsyncEvent]s of type [T]
 * without requiring a dedicated listener class.
 *
 * If [ignoreCancelled] is `true`, the handler is skipped once a
 * [SurfCancellableEvent] has been cancelled. Handlers with
 * MONITOR priority are always called.
 *
 * @return the subscription that removes exactly this handler
 */
inline fun <reified T : SurfAsyncEvent> SurfEventBus.onAsync(
    priority: SurfEventPriority = SurfEventPriority.NORMAL,
    ignoreCancelled: Boolean = true,
    crossinline handler: suspend (T) -> Unit,
): SurfEventSubscription {
    return registerAsyncHandler(T::class.java, priority, ignoreCancelled) { event ->
        handler(event)
    }
}
