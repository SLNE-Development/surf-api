# Action bar and sidebar

`actionbar/` plus `common/core/impl/.../impl/actionbar/ActionBarServiceImpl.kt`, and the Paper
consumer under `platform/paper/api/.../sidebar/`. Every `Component` here is Adventure's text
component.

## `ActionBarService`

One function, reached through the `Audience` extensions rather than directly:

```kotlin
fun sendActionBar(
    scope: CoroutineScope,
    audience: Audience,
    duration: Duration,
    interval: Duration = 1.seconds,
    fadeOut: Boolean = false,
    autoCancelPlayer: Boolean = true,
    computation: () -> Component,
    afterTick: (() -> Unit)? = null,
    onFinish: ((ActionBarFinishReason) -> Unit)? = null,
): Job
```

Two `Audience` extensions wrap it, both returning the `Job`:

```kotlin
// trailing lambda, the common case
player.sendActionBar(scope, 5.seconds) { info("Loading...") }

// with callbacks - textComputation is not last, so name it
player.sendActionBar(
    scope = scope,
    duration = 5.seconds,
    textComputation = { info("Loading...") },
    onFinish = { reason -> /* … */ },
)
```

`textComputation` is a `SurfComponentBuilder.() -> Unit`; the service-level `computation` is a plain
`() -> Component`. The service is the `@Service` `ActionBarServiceImpl` in surf-api's root context,
so the extensions work from common code on every platform; a bean can also inject
`ActionBarService` directly.

### What it guarantees

- `require(duration.isPositive())` and `require(interval.isPositive())` - both throw
  `IllegalArgumentException` immediately, before any job is launched.
- The loop recomputes the component every tick and sleeps `interval - elapsed`, so a slow
  `computation` eats into the interval instead of drifting.
- A `computation` that throws is logged at `WARNING` with the cause, at most every 900 ms, and that
  tick sends nothing. The loop keeps going. Same for `afterTick`.
- `autoCancelPlayer = true` (default): if the audience has a UUID pointer and the core says it is a
  player, the job ends as soon as the platform no longer finds that player online.
- `onFinish` runs exactly once from `Job.invokeOnCompletion`, with
  `COMPLETED` (duration elapsed), `AUTO_CANCELLED` (player left), `CANCELLED` (the job was
  cancelled) or `FAILED` (anything else threw). A throwing `onFinish` is logged, not propagated.
- `fadeOut = false` (default) sends `Component.empty()` once the loop ends normally, so the bar
  disappears at once. `fadeOut = true` leaves the last component to fade on the client. Either way
  the clear is behind an `ensureActive()`, so a **cancelled** job never clears the bar - cancel and
  the last frame hangs there for its natural ~3 seconds.

### What it does not guarantee: overlap

There is no registry, no per-audience lock, no deduplication. Two calls for one audience produce two
independent jobs writing to the same single action bar slot every interval, and the player sees
whichever ticked last. When the first one finishes with `fadeOut = false` it clears the slot,
blanking the second job's output until its next tick.

The service hands you a `Job` and that is the whole concurrency story. If a feature can start a
second action bar for the same player, store the job and cancel it first:

```kotlin
private val jobs = ConcurrentHashMap<UUID, Job>()

fun showCountdown(player: Player, scope: CoroutineScope) {
    jobs.remove(player.uniqueId)?.cancel()
    jobs[player.uniqueId] = player.sendActionBar(scope, 10.seconds) {
        info("Teleport in ")
        variableValue(remaining(player))
        info("s")
    }.also { job ->
        job.invokeOnCompletion { jobs.remove(player.uniqueId, job) }
    }
}
```

For a single frame with no repetition, use `Audience.sendActionBar { }` from
`messages/adventure/audience-extension.kt` - no scope, no job, nothing to cancel.

## Paper sidebar

`platform/paper/api/.../sidebar/` is a packet-based sidebar and the main consumer of this layer.
Three entry points, each taking the owning plugin: `sidebar(plugin) { }` (manual viewers, manual
updates), `autoUpdatingSidebar(plugin) { }` (manual viewers, `updateInterval`) and
`globalSidebar(plugin) { }` (every online player).

`SidebarBuilder` takes either a `Component` or a builder block for everything:

| Component form | Builder form |
| --- | --- |
| `title(title)` | `buildTitle { }` |
| `title { viewer -> … }` (suspend, per viewer) | `buildViewerTitle { viewer -> }` |
| `sharedTitle { }` (suspend, once per update) | `buildSharedTitle { }` |
| `line(text, score = null)` | `buildLine(score = null) { }` |
| `line { viewer -> }` | `buildViewerLine { viewer -> }` |
| `lines { viewer -> List<SidebarLine> }` | `buildViewerLines { viewer -> line(...) }` |
| `sharedLine { }`, `sharedLines { }` | `buildSharedLine { }`, `buildSharedLines { }` |
| `gradientLine(text, start, end)` | `buildGradientLine(start, end) { }` |

plus `maxLines` (1..15, extra lines discarded), `emptyLine()`, `separator()` (a white-to-gray
gradient rule) and `animatedLine(frames)`. `SidebarLine(text, score = null)` is the line type;
`score` is the content shown on the right.

**The threading contract**, from `SurfSidebar`: titles and lines are rendered asynchronously on a
background dispatcher for each viewer on every update, renderers may suspend, and code that needs
the viewer's region thread must switch with `withContext(dispatchers.entity(viewer))`, using the
plugin's `PaperDispatchers` bean. Rendering for one viewer never overlaps - extra update requests
while a render is in flight are coalesced into one follow-up - and only changed content is sent.
A failing renderer is logged and that viewer keeps its previous content. The sidebar closes itself
when the plugin disables and drops viewers when they leave. A sidebar may be created before its
plugin enables, even while the plugin's context refreshes; it renders once the plugin enables.
Creating one after the plugin's `PluginDisableEvent` throws `IllegalStateException`.

Building a component off the main thread is fine: components are immutable and the builder is local
to the lambda. Reading `player.location`, inventory contents or any world state is not - that is what
the `withContext` is for.

The renderers run in the sidebar's own scope, not in the plugin's, so `withEntity { }` fails there;
use the `withContext` form. A `line { viewer -> }` that reads world state without switching reads
it off-thread.

A player sees one sidebar at a time: all sidebars share the single sidebar display slot. The
sidebar shown last wins, and closing it or removing the viewer shows the one below it again.

`close()` is terminal: a closed sidebar ignores `update()` and cannot be shown again, so build a new
one instead. A line's `score` is a fixed `Component` or `null`. The sidebar DSL is Kotlin-only; it
has no Java overloads.
