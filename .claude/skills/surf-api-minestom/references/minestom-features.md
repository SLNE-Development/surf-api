# The Minestom-only parts of surf-api

Paths relative to `platform/minestom/api/src/main/kotlin/dev/slne/surf/api/minestom/` unless said
otherwise. `local/minestom-example/` and `local/minestom-example-plugin/` are the working samples.

Several of these need a server feature installed - see `references/server.md` for the two steps
(Gradle `withXxx()` plus runtime `withXxx()`).

## `chat/` - asynchronous and signed chat

Needs `withSignedChat()`.

`AsyncPlayerChatEvent` is the chat event Minestom does not have. It is a `SurfAsyncEvent` and a
`SurfCancellableEvent` fired through the surf event bus, so its listeners are `@SurfEventHandler`
beans. They run **off the tick thread** and may suspend or block without hurting the tick rate;
messages from one player are processed in order, so a slow listener only delays that player's next
message. The bean is registered when its plugin is enabled and unregistered when it is disabled.

```kotlin
@Component
class ChatFormat {
    @SurfEventHandler
    fun onChat(event: AsyncPlayerChatEvent) {
        event.renderer = ChatRenderer.viewerUnaware { _, name, message ->
            Component.text()
                .append(Component.text("[Example] ", NamedTextColor.AQUA))
                .append(name)
                .append(Component.text(": ", NamedTextColor.GRAY))
                .append(message)
                .build()
        }
    }
}
```

The event carries `player`, `viewers` (a `MutableSet<Audience>` - add or remove recipients),
`renderer`, `message` and `originalMessage` (unaffected by writes to `message`). `ChatRenderer` is a
`fun interface` with a **suspending** `render(source, sourceDisplayName, message, viewer)` called
once per audience; `ChatRenderer.viewerUnaware { source, name, message -> }` is the variant that
does not depend on the viewer.

Signature-preserving forwarding is `Player.sendSignedMessage(message, name, rendered)`:

```kotlin
for (player in ConnectionManager.onlinePlayers) {
    player.sendSignedMessage(message, name, rendered)
}
```

`SignedChat` is the root bean that looks holders up (`holder(player)`, `holder(uuid)`); the `Player`
extensions use it for you. Without `withSignedChat()` every lookup returns `null`.

A signed message crosses a server boundary as a `RemoteSignedMessage`, which carries its
`RemoteChatSender`. Both are plain classes with `@InternalSurfApi` constructors; only
`captureSignedMessage` and `decode` create them. Capture on the server of the sender, forward the
bytes of `encode()` through any transport, decode and send on the receiving server:

```kotlin
val captured = event.player.captureSignedMessage(event.signedMessage, rendered) ?: return
transport.publish(captured.encode())

val message = RemoteSignedMessage.decode(bytes)
player.sendRemoteSignedMessage(message, boundName)
```

The bytes are opaque and carry a format version, so every server that exchanges them runs the same
surf-api version; `decode` throws `IllegalArgumentException` for another one. Never copy the fields
by hand, because a field added later would be lost.

## `player/` - the surf player and its events

A surf server creates every player as `SurfMinestomPlayer` (or a subclass set through
`surfMinestomServer { playerFactory { ... } }`). It adds to Minestom's `Player`:

- Adventure's `PermissionChecker` pointer, resolved through `MinestomPermissions`, which
  `Audience.hasPermission` of surf-api-core reads
- game-mode switches that complete the way vanilla does - a spectator is hidden from everyone but
  other spectators, leaves its vehicle and stops using its item
- player-list entries that keep the signed chat session, and signed-message deletion through the
  server's signed chat

The viewer and viewable rule methods of `SurfMinestomPlayer` are final: the player visibility
feature owns the rules and calls these methods on the player.

Surf player events, in `player/event/`:

| Event | When |
| --- | --- |
| `AsyncPlayerCountEvent` | during configuration, to decide whether a full server admits the player. `result`, `Result.KICK_FULL`, `allow()` |
| `AsyncPlayerSpawnLocationEvent` | on the player's virtual configuration thread, so a stored location may be loaded there. Write `position` |
| `PlayerJoinEvent` | `joinMessage` |
| `PlayerQuitEvent` | `quitMessage` |
| `PlayerToggleFlightEvent` | cancellable |

`player/PlayerLimit` is a root bean: the limit `SurfMinestomServerBuilder.maxPlayers` sets up, with
`maxPlayers`, `playerCount` and `isFull`.

## `visibility/` - how many players a player sees

Needs `withPlayerVisibility()`, configured with the settings the example server uses:

```kotlin
withPlayerVisibility {
    maxVisible = 10
    activateAt = 15
    deactivateBelow = 8
}
```

When the limit is active, the server **owns** each player's viewer rule. Restricting what a player
sees therefore goes through the root bean `PlayerVisibility`, not `Player#updateViewerRule`, which
would drop the limit for that player. Inject it:

```kotlin
visibility.updateViewerRule(player) { entity -> entity !is Player || canSee(player, entity) }
visibility.updateViewerRule(player)                 // re-evaluate
visibility.updateViewerRule(player, null)           // lift the restriction
```

`isLimited(player)` says whether the limit currently restricts that player, `isManaged(player)`
whether the limit owns its viewer and viewable rules. Without the feature these functions simply
forward to the player's own viewer rule, so code written against `PlayerVisibility` also works on a
server that does not install it; the bean exists on every server.

## `npc/` - mannequin NPCs

Needs `withNpc()`, which installs StomNPCs on a process-wide event node and ships
`mixins.surf-api-minestom-server-npc.json`.

From `local/minestom-example/.../ExampleNpcs.kt`:

```kotlin
mannequinNpc("guide", instance, Pos(3.5, 41.0, 3.5, 135f, 0f)) {
    hologram = Component.text("Guide", NamedTextColor.GREEN)
    setEquipment(EquipmentSlot.MAIN_HAND, ItemStack.of(Material.COMPASS))
    onInteract { interaction ->
        interaction.player.sendMessage(Component.text("Try /example highlight!"))
    }
}
```

`MannequinNpcBuilder` has `hologram` (the text above the NPC), `profile` (`ResolvableProfile?`,
`null` for the default), `scale` (`1.0` is player-sized), `hologramOffset` (defaults to just above
the head, following `scale`), `description` (what the client renders *below* the mannequin; empty
hides the client's default label), `setEquipment(slot, item)` and `onInteract { }`, which may be
called more than once and receives a `MannequinInteraction` (`npc`, `player`, `hand`, `type`).
`mannequinNpc(...)` builds **and spawns**, and throws `IllegalStateException` when the NPC feature
is not installed.

The returned `MannequinNpc` is a surf interface, not a StomNPCs type: `id`, `entity` (the mannequin
`Entity`, for teleporting it), `updateHologram(text)`, `getEquipment(slot)` / `setEquipment(slot,
item)` and `remove()`.

## `highlight/` - outlining a single block for a single player

No feature needed; `BlockHighlights` is a plain object using block-display entities.

```kotlin
BlockHighlights.show(viewer, instance, position, NamedTextColor.AQUA)
BlockHighlights.hideAll(viewer)
```

`show(viewer, instance, position, color = null, block = instance.blockAtOrAir(position))` - the
colour is the glow colour (`null` uses the client default) and `block` is what the outline is drawn
as. Showing one where the same player already has one at that position replaces it, which is how a
highlight is refreshed after the block below changed. Nothing happens when the chunk is neither
loaded nor loadable.

A highlight **lives until it is taken back**, so whoever shows one owns it.
`hide(viewer, instance, position)` returns whether there was one, `hideAll(viewer)` returns how many
it removed, and the latter is what a player leaving calls for.

## `plugin/` - the plugin model

`SurfMinestomPlugin`, `PluginMeta` and `PluginManager` - see `references/plugin.md`.
`PluginManager.instance` throws when the plugins feature is not installed. A plugin's logic lives in
Spring beans, not in the plugin class.

## `coroutine/` - dispatchers and scopes

`MinestomDispatchers`:

| Dispatcher | What it does |
| --- | --- |
| `Main` | dispatches to the next tick through the scheduler manager, and implements `Delay`, so `delay()` and `withTimeout` work in ticks rather than wall-clock threads |
| `Blocking` | a virtual-thread-per-task executor, threads named `surf-blocking-<n>` |

A plugin launches in its own scope - `plugin.scope`, or the `CoroutineScope` bean its beans inject -
which is cancelled on disable. surf-api keeps three server-wide scopes, `minestomScope` (on `Main`),
`minestomAsyncScope` (on `Dispatchers.Default`) and `minestomBlockingScope` (on `Blocking`), for its
own defaults. They are `@InternalSurfApi`: they belong to no plugin and nothing cancels them, so
work started there outlives the plugin's beans and class loader.

`entity-scheduler.kt` bridges to an entity's own scheduler:

```kotlin
val y = entity.withEntity { it.position.blockY() }   // runs next tick on the entity's scheduler
```

`withEntity` throws `IllegalStateException` when the entity is already removed or in no instance
when called, and fails with a `CancellationException` when the entity is removed before the block
ran; the block then never runs.
`Collection<T>.withEntities(block)` runs the block for every entity on its own scheduler and
collects the results in the order of the entities.

`delayTicks(n)` (`DelayTicks.kt`) suspends for `n` ticks of the server scheduler, whatever
dispatcher the coroutine runs on. `entity.delayTicks(n)` waits for `n` ticks of the entity's own
scheduler and is cancelled when the entity is removed. `Int.ticks` is `n * 50` ms of wall-clock
time, so `delay(n.ticks)` on `Main` can resume a tick later than `delayTicks(n)`.

**The tick trap**: nothing dispatched to `Main` or an entity scheduler runs while the server starts
or stops. A plugin's `onLoad`/`onEnable`/`onDisable`, a feature's `load`/`enable`/`disable` and a
shutdown action must never wait for such work - launch it in a scope instead.

## `extension/` and `event/`

`extension/events.kt` has the reified `EventNode<Event>.addListener<T> { }` used everywhere.
`extension/instance.kt` has `buildInstance { }`. `extension/entity.kt` has `Entity.nameComponent`,
the custom name or the entity type name. `extension/server.kt` exposes every `MinecraftServer`
manager and registry as a property (`ConnectionManager`, `SchedulerManager`, `CommandManager`,
`GlobalEventHandler`, the registries, ...), which is why example code reads
`ConnectionManager.onlinePlayers` rather than `MinecraftServer.getConnectionManager()`.
`extension/entity.kt` and `extension/registry.kt` cover entity metadata editing and registry
lookups.

`event/EventRegistrar` is a `fun interface` for grouping listeners so they can be handed to a node.
A bean of a plugin that implements it registers on a child node of the plugin's event node; a
registrar given to the server's `listeners(...)` registers on the server's node:

```kotlin
class WelcomeListener : EventRegistrar {
    override fun register(node: EventNode<Event>) {
        node.addListener<PlayerSpawnEvent> { it.player.sendMessage("Welcome!") }
    }
}

surfMinestomServer {
    listeners(WelcomeListener())
}
```
