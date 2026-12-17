---
name: surf-api-events
description: Use when working with surf-api events - declaring a SurfSyncEvent or SurfAsyncEvent, making one cancellable with SurfCancellableEvent, firing it with call()/callSync/callAsync, registering a listener as a bean with @SurfEventHandler methods or through an injected SurfEventBus with on/onAsync, choosing a SurfEventPriority or using ignoreCancelled, wanting a suspending listener, deciding between the surf event bus and the platform's own (Bukkit HandlerList/Listener, Minestom EventNode), or diagnosing "must not be suspend", "No @SurfEventHandler methods found", "must take exactly one parameter", a listener that never fires, or an exception swallowed inside a listener.
---

# surf-api events

Every claim below comes from `common/event/api/src/main/kotlin/dev/slne/surf/api/event/`,
`common/core/impl/src/main/kotlin/dev/slne/surf/api/core/server/impl/event/` and, for listener
beans, `common/core/impl/.../core/server/spring/SurfEventHandlerBeans.kt`. Read those files when in
doubt; they are the only source of truth.

The contracts are their own module, `surf-api-event-api`. You do not name it: every published
coordinate that carried them re-exports it. The implementation stays in `surf-api-core-impl` --
nothing compiles against it, so an `-impl` module of its own would buy no boundary.

## One bus, two flavours

`SurfEvent` is a **sealed** marker interface. You never implement it directly - you extend one of
its two abstract subclasses, and the choice is permanent because it decides how the event is
dispatched:

| Base | Dispatched by | Listeners may suspend |
| --- | --- | --- |
| `SurfSyncEvent` | `callSync`, on the calling thread | no |
| `SurfAsyncEvent` | `callAsync`, a `suspend` function | yes |

```kotlin
class PlayerAfkStateChangeEvent(
    val playerUuid: UUID,
    val fromState: Boolean,
    val toState: Boolean,
) : SurfSyncEvent()

data class ShopRestockEvent(
    val shopId: String,
) : SurfAsyncEvent()
```

Make it cancellable by also implementing `SurfCancellableEvent`, which needs one override:

```kotlin
class PlayerJoinMessageEvent(
    val player: Player,
    var message: Component,
) : SurfSyncEvent(), SurfCancellableEvent {
    override var isCancelled = false
}
```

`cancel()` is a default method on the interface. A property a listener is meant to change has to be
a `var`.

## Publishing

The base classes carry the convenient form; `call()` returns **`false` when the event ended up
cancelled**, `true` otherwise (always `true` for a non-cancellable event):

```kotlin
val event = PlayerJoinMessageEvent(player, message)
if (event.call()) {              // SurfSyncEvent.call(), plain function
    broadcast(event.message)
}

val restock = ShopRestockEvent(shopId)
if (restock.call()) { … }        // SurfAsyncEvent.call(), suspend function
```

The bus functions underneath return the event itself, not a boolean: `eventBus.callSync(event)`
and `suspend eventBus.callAsync(event)` on an injected `SurfEventBus`. Use them when you want the
fluent form; use `call()` when you want the cancellation answer.

Firing an async event needs a coroutine. Nothing in the event API creates one for you.

## Registering a listener

`SurfEventBus` is a bean of surf-api's root context, so every plugin bean can inject it. Plugin code
reaches the bus only that way; the companion accessor `SurfEventBus.instance` is
`@InternalSurfApi`.

### Annotated methods on a bean

```kotlin
@Component
class ShopListener {
    @SurfEventHandler
    private fun onAfk(event: PlayerAfkStateChangeEvent) { … }

    @SurfEventHandler(priority = SurfEventPriority.HIGH, ignoreCancelled = false)
    private suspend fun onRestock(event: ShopRestockEvent) {
        delay(1.seconds)
    }
}
```

surf-api registers every singleton bean of a plugin context whose class declares or inherits a
`@SurfEventHandler` method, in the plugin's enable phase, before the `onEnable` hooks run. It
unregisters them when the plugin is disabled, before the `onDisable` hooks and also when the enable
fails, so no event fired from then on, also by a hook, reaches them. This holds on Paper, Velocity
and Minestom; beans of the plugin's ancestor contexts are not scanned. The standalone runtime does
the same for its root context, which hosts the application: `SurfApiStandaloneBootstrap.enable`
registers the beans and `shutdown` unregisters them, and a microservice gets this through `adopt`.
Do not also call `registerListeners` on such a bean: the bus does not deduplicate, so every handler
would fire twice.

`registerListeners(listener)` registers an object by hand, and `unregisterListeners(listener)`
removes every handler registered from that exact instance. Either way the bus walks the class and
its superclasses, so inherited handlers are picked up, and private methods are fine - the invoker
uses a private lookup. Rules checked at registration, each throwing immediately (for an
auto-registered bean, the plugin's enable fails):

- exactly one parameter (a trailing `Continuation` on a suspend function does not count), and its
  type must be a `SurfEvent` subclass
- not `static`
- not `suspend` when the parameter is a `SurfSyncEvent` - "must not be suspend"
- the declaring class must be reachable from the bus's lookup, else `IllegalAccessException`
- at least one `@SurfEventHandler` method on the object, else "No @SurfEventHandler methods found"

### Lambdas

```kotlin
@Service
class AfkAudit(private val eventBus: SurfEventBus) : SurfLifecycle {
    private val subscriptions = ArrayList<SurfEventSubscription>()

    override suspend fun onEnable() {
        subscriptions += eventBus.on<PlayerAfkStateChangeEvent> { event -> … }
        subscriptions += eventBus.onAsync<ShopRestockEvent>(
            priority = SurfEventPriority.MONITOR,
        ) { event ->
            audit(event)
        }
    }

    override suspend fun onDisable() {
        for (subscription in subscriptions) {
            subscription.unsubscribe()
        }
    }
}
```

`on` / `onAsync` are reified extensions on a `SurfEventBus` receiver over
`registerHandler(eventClass, priority, ignoreCancelled, handler)` and `registerAsyncHandler(…)`.
Both default to `priority = SurfEventPriority.NORMAL, ignoreCancelled = true`, and both return a
`SurfEventSubscription` - **keep it**, it is the only way to unregister. `unsubscribe()` removes
exactly that handler, and so does `close()`, which makes `use { }` work for a handler with a limited
lifetime. A second call does nothing. surf-api does not unregister lambda handlers for you.

## Priority, ordering and cancellation

`SurfEventPriority` is `LOWEST, LOW, NORMAL, HIGH, HIGHEST, MONITOR`, invoked in that order.
Handlers of equal priority run in registration order (a global counter), so ordering is
deterministic but depends on which plugin registered first - do not rely on it across plugins.

`ignoreCancelled` defaults to **`true`**, the opposite of Bukkit's default: by default a handler is
**skipped** once an earlier handler cancelled the event. Pass `ignoreCancelled = false` to keep
seeing cancelled events. `MONITOR` handlers always run regardless, and are expected to observe
only - that is convention, not enforced.

Handlers always run **sequentially**, one after another, never in parallel, for both flavours.

## Which event system to use

| Situation | Use |
| --- | --- |
| Something happening in Minecraft itself (join, block break, damage) | the platform's own events |
| A surf-api or cross-plugin signal that other surf plugins should be able to observe or veto | `SurfSyncEvent` / `SurfAsyncEvent` on the surf bus |
| You need listeners that suspend or do I/O | `SurfAsyncEvent` |

A plugin's platform listeners are beans too: surf-api registers Paper `Listener` beans, Velocity
beans with `@Subscribe` methods and Minestom `EventNode` beans in the enable phase. On Paper,
`platform/paper/api/.../paper/event/listener-extension.kt` gives you Bukkit registration helpers for
listeners that are not beans (`Listener.register()`, `Listener.unregister()`,
`plugin.listen<T> { }`, `SingleListener<T>`), and `platform/paper/api/.../paper/event/common/` holds
the surf-bus events Paper declares. On Minestom, an `EventRegistrar` bean registers on a child node
of its plugin's event node, an `EventRegistrar` passed to `surfMinestomServer { }` contributes to
the server's node, and `AsyncPlayerChatEvent` is a `SurfAsyncEvent` whose listeners are
`@SurfEventHandler` beans. `@ManualListenerRegistration` skips a Minestom `EventNode` or
`EventRegistrar` bean. Details: `references/platform-events.md`.

## Traps

- **Pick the right base class.** A handler for a `SurfSyncEvent` can never suspend, and a
  `SurfAsyncEvent` can only be fired from a coroutine. Changing the base later is a breaking change
  for every listener.
- **Blocking work in a sync listener blocks the publisher.** `callSync` runs handlers on the calling
  thread, which on Paper is usually the main thread. Database or HTTP work belongs in a
  `SurfAsyncEvent` handler - and even there handlers are sequential, so a slow one delays every
  later handler and the `call()` that is awaiting them.
- **Exceptions are swallowed.** A throwing handler is logged at SEVERE and dispatch continues. Your
  listener's failure will not surface to the publisher and will not cancel the event - check the
  log.
- **`ignoreCancelled = true` is the default.** A listener that must see cancelled events needs
  `ignoreCancelled = false`, or `MONITOR`.
- **Polymorphic dispatch is real.** A handler for a supertype fires for every subtype
  (`isAssignableFrom`). Narrow the parameter type if you only want one event.
- **Cancellation is re-read before every handler.** A handler that sets `isCancelled = false` again
  makes all later handlers run, and the event's `call()` then returns `true`.
- **Keep the subscription.** `unregisterListeners` is for objects passed to `registerListeners` and
  matches by identity. Passing it a subscription, the event class or the enclosing object of a
  lambda removes nothing.
- **Unregister what you registered by hand.** Handlers live in the root context's bus, which
  outlives every plugin. surf-api unregisters `@SurfEventHandler` beans on disable; a lambda
  handler or an object passed to `registerListeners` keeps firing, and keeps its plugin's classes
  alive, until you unsubscribe or unregister it in `onDisable`.
- **Async handlers inherit the publisher's coroutine context.** `callAsync` calls `ensureActive()`
  before each handler, so cancelling the publishing coroutine stops the remaining handlers
  mid-dispatch. A `CancellationException` thrown by a handler itself is only logged.
- **No runtime, no bus.** `call()` reads the bus from surf-api's installed root context, and reads
  it again after a new root is installed, as after a standalone `shutdown()` and second `bootstrap`.
  Without a running platform runtime - a missing `-impl` module, or a call before surf-api has
  started - it fails with "surf-api's root context has not been started yet …".
- **IntelliJ reports handlers as unused.** surf-api calls `@SurfEventHandler` methods through
  generated invokers, so add `dev.slne.surf.api.event.SurfEventHandler` under **Settings > Editor >
  Inspections > Unused declaration > Entry points > Annotations**. An entry for the pre-4.0
  package `dev.slne.surf.api.core.event` matches nothing; see the `surf-api-components` skill.

Dispatch internals, the hidden-class invokers and the exact exception and cancellation semantics:
`references/dispatch-and-invokers.md`. Declaring beans, `SurfLifecycle` and the plugin context:
the `surf-api-components` skill.
