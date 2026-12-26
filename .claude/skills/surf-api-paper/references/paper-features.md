# The Paper-only parts of surf-api

Every path is relative to `platform/paper/api/src/main/kotlin/dev/slne/surf/api/paper/`, the
implementations to `platform/paper/impl/src/main/kotlin/dev/slne/surf/api/paper/server/impl/`.
Working examples live in `local/paper-plugin-test/src/main/kotlin/.../command/subcommands/`.

Every service here is an interface whose implementation is a bean of surf-api's root Spring
context, except `SurfPaperPacketListeners`: each plugin context holds its own. A plugin bean gets
the service by constructor injection. The extension functions (`Block.pdc()`, the sidebar DSL) read
the same beans. Either way they only work inside a running server with the `surf-paper-api`
plugin enabled.

## `sidebar/` - packet sidebars

Three entry points in `sidebar/sidebar-dsl.kt`, each taking the owning `Plugin`:

| Function | Returns | Viewers | Updates |
| --- | --- | --- | --- |
| `sidebar(plugin) { }` | `SurfViewerSidebar` | you add and remove them | you call `update()` |
| `autoUpdatingSidebar(plugin) { }` | `SurfAutoUpdatingSidebar` | you add and remove them | on `updateInterval` |
| `globalSidebar(plugin) { }` | `SurfGlobalSidebar` | every online player | on `updateInterval` |

The contract, from the doc comments on `SurfSidebar`:

- Titles and lines render **asynchronously per viewer** on a background dispatcher, not on the
  viewer's thread, and renderers may suspend. To touch state that needs the viewer's region thread,
  switch with `withContext(dispatchers.entity(viewer))`, using the plugin's injected
  `PaperDispatchers`.
- Rendering never overlaps for the same viewer; extra update requests are coalesced into one
  follow-up render, and only changed content is sent.
- A failing renderer is logged and that viewer keeps its previous content.
- A sidebar can be created in any phase until its plugin is disabled, including while the plugin's
  context refreshes. It renders once the plugin is enabled and fails to create with
  `IllegalStateException` after the plugin's `PluginDisableEvent`. It closes itself when the plugin
  is disabled, and drops viewers when they leave. `close()` is final: a closed sidebar (`isClosed`)
  cannot be shown again, so create a new one.
- All sidebars share the player's single sidebar display slot. The sidebar shown last wins, and
  closing it or removing the viewer shows the one below it again.

`SidebarBuilder` (`sidebar/SidebarBuilder.kt`) distinguishes three kinds of content:

- static - `title(Component)`, `line(text, score = null)`, `emptyLine()`
- per viewer - `title { viewer -> }`, `line { viewer -> }`, `scoredLine { viewer -> SidebarLine }`,
  `lines { viewer -> List<SidebarLine> }`
- shared, rendered once per update for everyone - `sharedTitle { }`, `sharedLine { }`,
  `sharedLines { }`

plus `animatedLine(frames)` which advances one frame per update, and gradient lines. `maxLines` is
a `@Range(from = 1, to = 15) Int`; extra lines are discarded. `SidebarLine(text, score = null)` is
the line data class; a score is a fixed `Component`. The DSL is Kotlin-only: there are no Java
overloads. The `build*` variants `buildTitle`, `buildViewerTitle`, `buildSharedTitle`,
`buildLine`, `buildViewerLine`, `buildSharedLine` and `buildGradientLine` take a
`SurfComponentBuilder` block instead of a `Component` - see `surf-api-messages`.
`buildViewerLines` and `buildSharedLines` open a `SidebarLinesBuilder` instead, which offers
`line`, `buildLine`, `buildScoredLine` and `emptyLine`.

Adapted from `local/paper-plugin-test/.../subcommands/SidebarTest.kt`:

```kotlin
@Service
class LobbySidebar(private val plugin: Plugin, private val dispatchers: PaperDispatchers) {

    fun create(): SurfAutoUpdatingSidebar = autoUpdatingSidebar(plugin) {
        updateInterval = Tick.of(20).toKotlinDuration()
        maxLines = 12

        buildViewerTitle { viewer -> primary("Lobby "); variableValue(viewer.name) }
        buildViewerLines { viewer ->
            val height = withContext(dispatchers.entity(viewer)) { viewer.location.blockY }
            buildScoredLine({ info("Height") }, { variableValue(height) })
        }
        buildSharedLine { info("Online: "); variableValue(Bukkit.getOnlinePlayers().size) }
        separator()
    }
}

val bar = lobbySidebar.create()
bar.addViewer(player)
// ...
bar.close()
```

Pass your own plugin: the sidebar belongs to it and closes with it.

There is no `scoreboard/` package and no scoreboard-library (`net.megavex`) on the classpath; use
`sidebar/`. The sidebar sends its own packets and exposes no `ScoreboardLibrary`, so custom teams
and objectives are out of its scope. To port 3.x scoreboard code, follow section 18 of
`MIGRATION-4.0.md` in the repository root, which maps each scoreboard type to its sidebar
counterpart.

## `pdc/` - block persistent data

Bukkit has no persistent data container for a block; this adds one, stored per chunk.

```kotlin
import dev.slne.surf.api.paper.pdc.block.pdc

block.pdc().set(NamespacedKey(plugin, "owner"), PersistentDataType.STRING, player.name)
```

`CustomBlockPersistentDataContainer` is a `PersistentDataContainer` plus `chunk`,
`copyTo(block)` and `clear()`. `BlockPdcProvider.getPdc(block)` is the non-extension form. A
container is a live view of the chunk's data: every container of one block sees the same state,
and a held container keeps working.

Use a container on the thread that owns the block's region. Every call resolves the chunk, and an
unloaded chunk is loaded synchronously, so load it first. `local/paper-plugin-test/.../
BlockPdcContainerTest.kt` goes through `world.doInChunkAsync(location.chunkX, location.chunkZ) { }`
from `dev.slne.surf.api.paper.util`, which is the pattern to copy on Folia.

## `nms/listener/` and `packet/` - packet handlers and packet lore

Two independent things.

**Packet handlers** (`nms/listener/`) are `@NmsUseWithCaution`. A handler is a method of a bean
annotated with `@PacketHandler` that takes one `PacketEvent<P>` and returns `Unit`; `P` is a wrapper
packet from `nms/listener/packets/`, and its sealed root (`NmsServerboundPacket` or
`NmsClientboundPacket`) fixes the direction. Modeled on
`local/paper-plugin-test/.../listener/ChatListener.kt`:

```kotlin
@Component
@OptIn(NmsUseWithCaution::class)
class ChatListener {

    @PacketHandler
    fun onSystemChat(event: PacketEvent<SystemChatPacket>) {
        log.info("Player {} receives {}", event.player?.name, event.packet.content)
    }
}
```

The plugin registers such beans at its enable and surf-api removes them when it disables. The
injected `SurfPaperPacketListeners` (bean `surfPaperPacketListeners`, one per plugin context)
registers a lambda instead and returns a `PacketSubscription` whose `close()` removes it earlier:

```kotlin
listeners.onServerbound<CommandSuggestionPacket>(priority = SurfEventPriority.HIGH) { event ->
    if (event.packet.command == "/secret") {
        event.isCancelled = true
    }
}
```

The rules, from the KDoc of `PacketHandler`, `PacketEvent` and `SurfPaperPacketListeners`:

- `PacketEvent<*>` and `PacketEvent<NmsPacket>` fail the plugin's enable, as does a handler that is
  `suspend`, static or takes another parameter. `onServerbound<SystemChatPacket>` does not compile.
- A handler for a type receives its subtypes, but only the packets that have a wrapper.
- `@PacketHandler(priority, ignoreCancelled)` orders like the event bus: `LOWEST` first, `MONITOR`
  last and read-only, equal priorities in registration order. Cancelling does not stop the
  dispatch; `ignoreCancelled` defaults to `true`, and a later handler may reset `isCancelled`.
  The packet is dropped after the last handler.
- `event.player` is `null` until the connection has a player. Handlers see packets from the moment
  surf-api attached to the connection, so one that needs the player returns early.
- Handlers run on the Netty event loop of the connection: they must not block, suspend or touch
  world state, and shared state must be thread-safe. Hand world work to `PaperDispatchers`.
- A serverbound handler that throws drops the packet and ends the dispatch; the failure is logged
  at SEVERE once per handler and packet type. A clientbound handler that throws is logged and the
  dispatch continues.
- A plugin cannot register raw `net.minecraft` handlers (`RawPacketEvent` is `@InternalSurfApi`).
  A packet-level feature that wrappers cannot express becomes a bridge function in surf-api.
- On disable, and when the enable fails, the plugin's handlers are removed and the running
  dispatches finish before the `onDisable` hooks start. A handler that runs longer than ten seconds
  is logged and no longer waited for.

See the `surf-api-nms` skill before touching anything here.

**Packet lore** (`packet/lore/`) rewrites the lore a client is shown without changing the item.
`SurfPaperPacketLoreHandler` is a `fun interface` whose `handleLore(loreToDisplay, pdc, itemStack)`
receives a *mutable* list that already holds the item's real lore plus whatever earlier handlers
added; inserting at index 0 puts your lines on top. Register through the injected
`SurfPaperPacketApi`:

```kotlin
packetApi.registerPacketLoreListener(plugin, key, handler, SurfPaperPacketLorePriority.LATE)
```

Handlers run in **ascending** priority order. `SurfPaperPacketLorePriority` provides `FIRST`
(`Short.MIN_VALUE`), `EARLY` (`-16384`), `NORMAL` (`0`), `LATE` (`16384`) and `LAST`
(`Short.MAX_VALUE`); a handler may carry its own default in `priority`, and the value passed at
registration wins. Every registration takes the owning `Plugin`, and
`unregisterPacketLoreListener(plugin)` removes all of that plugin's handlers;
`registerPacketLoreListenerGlobal(plugin, handler)` applies a handler to every item. surf-api
removes a plugin's handlers when the plugin is disabled or fails to load, and a registration for a
disabled plugin throws `IllegalStateException` until the plugin enables again.

## `visualizer/` - block-display outlines

`SurfPaperVisualizerApi` is injected like the other services and needs no opt-in.

| Factory | Visualizer |
| --- | --- |
| `createSingleLocationVisualizer(plugin, location)` | `SurfVisualizerSingleLocation` |
| `createMultiLocationVisualizer(plugin, world)` | `SurfVisualizerMultipleLocations` |
| `createAreaVisualizer(plugin, world, initialSettings = null, initialCorners = emptyList(), useHighestYBlock = false, placeDelay = Duration.ZERO)` | `SurfVisualizerArea` |

Every visualizer belongs to the `plugin` that creates it, and surf-api closes a plugin's
visualizers, area visualizers included, when the plugin is disabled. One created for a plugin that
is already disabled stays open until closed. The world of a multi or area visualizer is
fixed at creation, so its positions are `FinePosition`s; the single visualizer is anchored to a
`Location`. The visualizers copy every `Location`, position and `BlockDisplaySettings` they receive
and hand out copies, so changing such an object later changes nothing. The area visualizer outlines
the convex hull of its corners, and every one of its mutators throws `IllegalStateException` after
`close()`.

`getByUid(uid)` finds a live one. Every `SurfVisualizer` is `AutoCloseable` and has `uid`,
`startVisualizing()`, `stopVisualizing()`, `isVisualizing()`, `viewerUuids`, `addViewer(player)`,
`removeViewer(...)`. The block shown comes from `BlockDisplaySettings` (an NMS bridge type) via
`settings { blockData = ... }`. Example:
`local/paper-plugin-test/.../visualizer/SingleLocationVisualizerTest.kt`.

## `glow/` - per-viewer glowing

`SurfGlowingApi` makes a target glow for one viewer only:

```kotlin
@Service
class Highlighter(private val glowing: SurfGlowingApi) {

    fun mark(entity: Entity, viewer: Player) = glowing.makeGlowing(entity, viewer, NamedTextColor.RED)

    fun unmark(entity: Entity, viewer: Player) = glowing.removeGlowing(entity, viewer)
}
```

`makeGlowing` takes an `Entity` (colour optional), a `Block` or a `Location` (colour required for
the last two). `removeGlowing` takes the same targets and also a raw entity id. Nothing is
persisted - whoever makes something glow is responsible for removing it.

## `inventory/insertion/` - item insertion

An insertion plan answers how much of an item fits into an inventory before anything changes, for
example to tell a player whether a reward or a purchase fits:

```kotlin
val plan = player.planInsertion(ItemStack.of(Material.DIAMOND), 200)

if (!plan.canFit) {
    player.sendText {
        appendErrorPrefix()
        error("Dir fehlt Platz für ")
        variableValue(plan.leftover)
        error(" Items.")
    }
    return
}

val result = plan.commit()
```

- `Inventory.planInsertion(item, amount)` works on any Bukkit inventory; `Player.planInsertion` is
  the shortcut for the player's inventory. The amount of `item` itself is ignored, and `amount`
  may exceed one stack.
- Several items are planned as one set: `planInsertion(vararg items)` and
  `planInsertion(items: Collection<ItemStack>)` count each stack's own amount,
  `planInsertion(items: Map<ItemStack, Int>)` the amount each key maps to. The set fits only when
  everything fits together. Similar items merge into one entry; `entries` and `leftoverOf(item)`
  give the leftover per item, `leftover` the total.

  ```kotlin
  val plan = player.planInsertion(mapOf(sword to 1, arrows to 128))
  val missingArrowSpace = plan.leftoverOf(arrows)
  ```

- On a player inventory, only the storage slots count: armor, offhand and crafting grid stay
  untouched. `includeOffhand = true` on the `Player` overloads lets the offhand take what the
  storage slots leave over. Every other inventory uses all its slots.
- `canFit` and `leftover` describe the inventory when the plan was made. The plan runs Bukkit's own
  `addItem` on a copy of the slots in scope, so similarity follows `ItemStack.isSimilar` and each
  item's own max stack size, including the `MAX_STACK_SIZE` data component.
- A plan copies the items it is given, and `Entry.item` returns a new copy on every call, so
  changing either afterwards does not change what `commit` inserts.
- `commit(policy)` inserts into the current inventory under an `ItemInsertionPolicy`:
  - `REJECT` (default) plans again and inserts nothing when the items no longer fit together.
  - `PARTIAL` inserts what fits.
  - `DROP` inserts what fits and drops the rest so that it never despawns: at the player, owned by
    the player, or at the center of the inventory's location without an owner. An inventory without
    a location, such as one from `Bukkit.createInventory`, throws `IllegalStateException` before
    anything changes, even when everything fits.

  The `ItemInsertionResult` carries `inserted` and `leftover` in total, per item in `entries`, and
  through `insertedOf(item)` and `leftoverOf(item)`. Under `DROP`, the leftover is what was dropped.
- Planning and committing run on the thread that owns the inventory: the holding entity's thread,
  or the region thread of the inventory's location. An inventory with neither, such as one from
  `Bukkit.createInventory`, belongs to no region, so every tick thread owns it, for example the
  region thread of a player who clicks in it. Anywhere else they throw `IllegalStateException`.
- The suspending variants switch to an owning thread themselves: `planInsertionAsync` with the
  same eight overloads as `planInsertion`, and `commitAsync(policy)` on the plan. For an inventory
  without a region, they stay on a tick thread and switch to the global region thread from any
  other thread. A whole flow then reads as one coroutine of the plugin, started from any thread:

  ```kotlin
  scope.launch {
      val plan = player.planInsertionAsync(reward, 64)
      if (!plan.canFit) return@launch

      plan.commitAsync(ItemInsertionPolicy.DROP)
  }
  ```

  They switch through the calling plugin's `PaperDispatchers`, so they need a coroutine of a surf
  plugin, such as one of its injected `CoroutineScope` or a suspending command executor, and throw
  `IllegalStateException` in any other coroutine. A coroutine cancelled before the commit starts
  leaves the inventory unchanged; a commit that has started completes. When the entity that holds
  the inventory is removed first, the call fails with a `CancellationException`, as `withEntity`
  does.

## `inventory/removal/` - item removal

A removal plan answers whether an inventory holds enough of one or more items before anything
changes, for example to check whether a player can pay a price or a crafting cost:

```kotlin
val plan = player.planRemoval(ItemStack.of(Material.EMERALD), 32)

if (!plan.isAvailable) {
    player.sendText {
        appendErrorPrefix()
        error("Dir fehlen ")
        variableValue(plan.missing)
        error(" Smaragde.")
    }
    return
}

val result = plan.commit()
```

- `planRemoval` has the same four overloads as `planInsertion`: one item and an amount, `vararg`
  items, a `Collection<ItemStack>` and a `Map<ItemStack, Int>`. The amount may be spread over any
  number of stacks. The set is available only when the inventory holds every item in full;
  `entries` and `missingOf(item)` give the missing amount per item, `missing` the total.
- Similarity follows `ItemStack.isSimilar`: an item with a different name, enchantment or other
  data does not count.
- On a player inventory, only the storage slots count. The `Player` overloads take
  `includeOffhand = true` and `includeArmor = true` to count the offhand and the worn armor as
  well; a commit takes from the storage slots first, then the offhand, then the armor. Every other
  inventory uses all its slots.
- `isAvailable` and `missing` describe the inventory when the plan was made. Planning runs Bukkit's
  own `removeItem` on a copy of the slots in scope; committing runs it on the inventory itself.
- A plan copies the items it is given, and `Entry.item` returns a new copy on every call, so
  changing either afterwards does not change what `commit` removes.
- `commit(policy)` removes from the current inventory under an `ItemRemovalPolicy`:
  - `REJECT` (default) checks again with `containsAtLeast` and removes nothing when the inventory
    no longer holds every item in full.
  - `PARTIAL` removes what is there, up to each item's amount.

  The `ItemRemovalResult` carries `removed` and `missing` in total, per item in `entries`, and
  through `removedOf(item)` and `missingOf(item)`.
- The thread rule of item insertion applies: plan and commit on the thread that owns the
  inventory, or they throw `IllegalStateException`. `planRemovalAsync` and `commitAsync(policy)`
  switch to an owning thread themselves, with the same rules as for item insertion:

  ```kotlin
  scope.launch {
      val plan = player.planRemovalAsync(price, 16)
      if (!plan.isAvailable) return@launch

      plan.commitAsync()
  }
  ```

## `inventory/temporary/` - temporary inventory sessions

A temporary inventory session hands a player a temporary inventory for a while, such as the tools
of an editing mode, and gives the original inventory back afterwards. The terms are in
`GLOSSARY.md`; ADR 0001 explains why the original inventory lives only in the player's persistent
data container.

```kotlin
val result = player.beginTemporaryInventorySession(plugin, EDIT_MODE) { inventory, state ->
    inventory.setItem(0, editTool)
    state.set(RETURN_WORLD, PersistentDataType.STRING, player.world.name)
}

if (result is TemporaryInventoryBeginResult.Started) {
    sessions[player.uniqueId] = result.session
}

// later, on the player's thread
sessions.remove(player.uniqueId)?.end()
```

- `Player.beginTemporaryInventorySession(plugin, key, fill)` suspends and runs the begin on the
  player's thread in the player's next tick, also when called there, so a begin from a menu click
  runs after the click took effect. In one step it moves the cursor item and the inputs of an
  open workstation menu (crafting grid, anvil, merchant and the like) into the inventory, closes
  the view, then moves the inputs of the player's own 2x2 crafting grid, which a view opened from
  the player's own inventory screen hides, stores all 43 slots (armor, offhand, body armor and saddle included) and the
  selected hotbar slot, empties the inventory and runs `fill`. `fill` gets the emptied
  `PlayerInventory` and an empty `PersistentDataContainer` for the plugin's own session state,
  which is stored with the original inventory. If `fill` throws, the original inventory comes
  back, nothing stays stored, and the exception is rethrown. If the calling coroutine is cancelled
  after the begin ran, the session ends again in the player's next tick with the cause `ENDED`.
- The `TemporaryInventoryBeginResult` is `Started(session)`, `AlreadyActive(key)` when the player
  already has a session (one per player), `Unstorable(slot, cause)` when an item of the original
  inventory cannot be serialized, `LooseItemsDoNotFit` when the cursor item, the workstation
  inputs or the inputs of the own crafting grid do not fit into the inventory, or
  `Unavailable(reason)`. The `Unavailable.Reason` is `PLAYER_UNAVAILABLE` (dead, offline or no
  longer in the world), `OWNER_DISABLED` (the owning plugin is disabled or being disabled),
  `UNREADABLE_PLAYER_DATA` (the player's data holds an entry this server cannot read; the player
  cannot begin any session until that entry is dealt with) or `VIEW_STAYS_OPEN` (another view
  replaced the closed one). Entries of the enum may be added, so a `when` over it needs an `else`.
  Every result except `Started` leaves the inventory as it was, with three exceptions that come
  with the open view closed and its cursor item and inputs in the inventory: only the inputs of
  an own grid hidden behind the open view do not fit (`LooseItemsDoNotFit`), `VIEW_STAYS_OPEN`,
  and `OWNER_DISABLED` reached while `fill` runs (the original inventory is restored).
- `TemporaryInventorySession` has `id`, `key`, `playerUuid` and `isActive`. `end()` runs on the
  player's thread and throws `IllegalStateException` anywhere else while the session is active;
  `endAsync()` switches there. Both return `false` at once, on any thread, when the session had
  already ended, so ending twice is harmless.
- The end puts back every slot the server can read and the selected hotbar slot, and fires
  `TemporaryInventoryEndEvent` on the player's thread before `end()` returns. The event carries the
  player, `key`, `sessionId`, `cause` (`TemporaryInventoryEndCause`), the stored `state` read-only
  and the `discardedItems`: the temporary items from the inventory, the cursor, the inputs of an
  open workstation menu and the player's own crafting grid. A view that hides the grid is closed;
  an end from an `InventoryCloseEvent` handler of that view makes Paper fire a second close event
  with the reason `PLUGIN`. An item the server cannot read, for example from a removed datapack,
  stays in the player's data and is logged. Items from older Minecraft versions are upgraded. An
  end that a listener starts while the same end runs, for example from `PrepareItemCraftEvent`,
  returns `false`.
- `Player.temporaryInventorySession` returns the active session or `null` from any thread.
- A session that a crash left in the player's data ends when the player next joins, before other
  join listeners run: the original inventory saved with it comes back and the event fires with
  `RECOVERED`. This works without the owning plugin installed; a recovered session cannot be
  resumed.
- A death ends the session with the cause `DEATH` inside `PlayerDeathEvent`. At priority
  `HIGHEST` surf-api clears every drop and sets keep inventory; at `MONITOR` it does both again,
  in case a later listener changed them, and puts the original inventory back, so the player
  respawns with it. A death that any listener cancels changes nothing. Temporary items on the
  cursor and in workstation inputs are discarded.
- A quit ends the session with the cause `QUIT` before the server saves the player, so the saved
  playerdata holds the original inventory. Temporary items on the cursor, in the crafting grid or
  in the inputs of an open workstation menu are discarded instead of dropped into the world.
- When the server stops, each session ends with the cause `SHUTDOWN` inside its owner's
  `PluginDisableEvent`, before the owner's disable phase, so the owner still receives the event
  while it is enabled. The players are about to be saved: revert state there, but do not teleport,
  because on SurfCanvas the region threads are already halted. The owner's own `onDisable` meets
  its sessions ended, and `endAsync()` there only returns `false`.
- When the owning plugin is disabled while the server keeps running, each session ends with the
  cause `OWNER_DISABLED` on the player's thread, scheduled through surf-api's own plugin. On Paper
  this runs after the owner's disable phase began, so its `@SurfEventHandler` beans, unregistered
  at the start of that phase, no longer receive the event. On Folia and SurfCanvas the end may run
  between its `PluginDisableEvent` and that unregistration, and the beans then still receive it.
  Listeners the owner registered by hand are never unregistered and receive it either way. State
  the owner changed outside the inventory, such as flight, stays unless its disable phase reverts
  it. From its `PluginDisableEvent` until it is enabled again, the plugin cannot begin sessions.
- The owning plugin keeps everything outside the inventory to itself: ender chest, experience,
  health, effects, game mode, flight and world border. It also keeps the temporary items where
  they belong while the session runs: surf-api does not stop drops, container access, pickups,
  crafting, creative-mode slot edits or world and game-mode changes. A plugin that clears the
  player's persistent data container deletes the original inventory too.

## `region/` - tick-thread assertions

`TickThreadGuard` fails fast when code runs on the wrong thread, which is what makes Folia bugs
findable. With an injected `guard: TickThreadGuard`:

```kotlin
guard.ensureTickThread(entity, "updating the shop display")
guard.ensureTickThread(world, position, 2, "placing blocks")
guard.ensureGlobalTickThread("changing world time")
```

Overloads cover a position, a position with a block radius, a chunk by coordinates, an entity, a
`BoundingBox` and an x/z pair; `reason` is part of the failure message.

## `placeholder/` - placeholder plugins

A plugin declares its placeholders once, and surf-api registers them with every supported
placeholder plugin that is installed: PlaceholderAPI and MiniPlaceholders, both soft dependencies of
the api plugin. A MiniPlaceholders older than 3.0 is ignored. Declare an expansion by annotating a
class with `@PlaceholderExpansion` and its placeholder methods with `@Placeholder`:

```kotlin
@PlaceholderExpansion("example", placeholders = [RankPlaceholders::class])
class CoinsExpansion(private val coins: CoinService) : PlaceholderExpansionFallback {

    @Placeholder("coins")
    fun coins(player: OfflinePlayer?): Component? = player?.let { coins.balanceText(it) }

    @Placeholder("top")
    fun top(player: Player, args: String): Component = coins.topLine(player, args)

    override fun onRequest(player: OfflinePlayer?, params: String): Component? = null
}
```

How each provider requests a placeholder and treats the returned component:

| | PlaceholderAPI | MiniPlaceholders |
| --- | --- | --- |
| Request | `%example_top_a_b%` | `<example_top:a:b>` |
| `String` argument | `a_b` | the tag arguments joined with `_` |
| `Component` | legacy section-sign text: colors and decorations stay; hover and click events, fonts and insertions are lost | unchanged, inserted as a self-closing tag |
| Players | any `OfflinePlayer`, or none | online players; none for placeholders that accept `null` |
| Fallback and `%example_%` | yes | no, it only knows declared names |
| Identifier held by another plugin | the later registration replaces the earlier one | the later registration fails |

- `@PlaceholderExpansion` is meta-annotated with `@Component` only: the class is scanned like any
  bean, with or without a placeholder plugin, so it must not reference a placeholder plugin's types.
- `PaperSpringRuntime` registers the expansion beans of the plugin's full context in the enable
  phase, before the `onEnable` hooks, and unregisters them on disable
  (`server/placeholder/PlaceholderExpansionBeans.kt`).
- The first parameter is `OfflinePlayer?` (every request, `null` without a player), a non-null
  Kotlin `OfflinePlayer` (requests with a player only) or `Player` (online players only). A skipped
  request stays unresolved without a call. The optional second `String` parameter gets the
  arguments, and the return type is `Component?`.
- A name that is not declared goes to `PlaceholderExpansionFallback.onRequest` when the annotated
  class implements it, and stays unresolved otherwise.
- `placeholders` lists further classes with `@Placeholder` methods. A Kotlin `object` contributes
  its instance, and a class with a bean in the plugin's context (ancestors included) contributes
  that bean; several matching beans fail the enable with `NoUniqueBeanDefinitionException`. Any
  other class is created through the context with its constructor injected, and destroyed on
  disable (`PlaceholderExpansionRegistration.createdInstances`).
- A blank `author` or `version` uses the plugin's `pluginMeta`. Identifiers and placeholder names,
  annotated or hand-built, consist of ASCII letters, digits and `-` (`requirePlaceholderName`), and
  match ignoring case; duplicate names, invalid signatures and `suspend` methods fail the plugin's
  enable.
- Methods are called through hidden-class invokers (`PlaceholderInvokers`), on whatever thread the
  provider resolves the placeholder, so they must be thread-safe.

Expansions built by hand go through `SurfPlaceholderHook`:

```kotlin
class CoinsPlaceholder : ManualPlaceholder("coins") {
    override fun parse(player: OfflinePlayer, args: List<String>): Component {
        return coins.balanceText(player)
    }
}

placeholderHook.register(ManualPlaceholderExpansion("example", listOf(CoinsPlaceholder())))
```

`ManualPlaceholderExpansion(identifier, placeholder, author, version, name)` defaults `author` and
`version` from the calling plugin's `pluginMeta`. Its placeholders get the arguments as a list:
PlaceholderAPI splits what follows the name at `_`, MiniPlaceholders passes the tag arguments.
`parseWithNoParams(player)` handles `%example_%`, and requests without a player stay unresolved.
surf-api does not unregister a hand-built expansion when the plugin that registered it disables, so
the plugin calls `unregister` itself.

`SurfPlaceholderHookImpl` is a root `SurfLifecycle` bean: it attaches registrations to the
providers in surf-api's `onEnable` (or right away once enabled) and detaches all of them in
`onDisable`. One lock guards the registry; identifiers are unique, ignoring case, across annotated
and hand-built expansions. A provider that rejects a registration after enable, such as an
identifier another plugin holds in MiniPlaceholders, fails it, and the other providers are
detached again. Unregistering leaves an expansion that replaced surf-api's under the same name in
place. PlaceholderAPI fires a synchronous Bukkit event on registration, so registration runs on the
main thread.

Each provider is a `PlaceholderProviderHook` bean of the root context with
`@ConditionalOnPlugin` (`server/placeholder/PlaceholderApiHook.kt`, `MiniPlaceholdersHook.kt`),
so none of a provider's types load without it. `MiniPlaceholdersHook` also carries
`@ConditionalOnClass` for the resolver types of 3.0. The hook injects all of them as a list; another
provider only adds such a bean and its soft dependency. A `TagResolver` that a plugin keeps from
MiniPlaceholders stops resolving an expansion once it is unregistered.

## `PermissionRegistry` - permission nodes

`PermissionRegistry` (`dev.slne.surf.api.core.permission`, `surf-api-core-api`) is an abstract class
that Paper, Minestom and Velocity share. Subclass it as an `object` so nodes are declared and
registered in one place. `create(permission, default, description)` registers the node and returns
the node string; `default` is a `PermissionDefault` (`TRUE`, `FALSE`, `OP` by default, `NOT_OP`):

```kotlin
object LobbyPermissions : PermissionRegistry() {
    val BUILD = create("lobby.build")
    val FLY = create(
        "lobby.fly",
        PermissionDefault.TRUE,
        description = "Allows flying in the lobby",
    )
}
```

On Paper each node becomes a Bukkit `Permission` in the plugin manager. A node that the plugin
manager already holds - from the same registry, another registry, another plugin or
`paper-plugin.yml` - stays as it is, so creating a node twice is safe and the first registration
decides its default and description. Minestom, Velocity and standalone register nothing.

The node registers when `create` runs, which is when the object is first touched. Touch it in the
load phase or later: in a bootstrapper or a `@BootstrapComponent`, surf-api's runtime has not loaded
and `create` throws `IllegalStateException`.

## `time/` - smooth time skipping

`SurfApiPaper.skipTimeSmoothly(...)`, on the injected `SurfApiPaper`, has two suspending overloads
for one world: world + ticks of world time, and world + `SkipOperation`. Both take an optional
`duration: Duration?`: the skip takes about that long, at about one step per server tick (the
steps are 50 ms of wall-clock time apart); `null` adds at most 100 world ticks per step. The time is
written on surf-api's main dispatcher, the global region on Folia, and the call works from any
coroutine context. `SkipOperations` holds the ready-made operations - `NEXT_SUNRISE`,
`NEXT_SUNSET`, `NEXT_DAY`, `NEXT_NOON`, `NEXT_NIGHT`, `NEXT_MIDNIGHT` - and
`SkipOperations.SkipOperation` is the functional interface for your own; it runs on that dispatcher
when the skip starts.

A world runs one skip at a time: a second call returns `TimeSkipResult.ALREADY_SKIPPING` until the
first one ends, fails or is cancelled. `SUCCESS` (`isSuccess`) means the skip ran to its last step,
not that the world holds the target time: other code can set the time, and on server builds with
world clocks a `ClockTimeSkipEvent` listener can cancel or change any step. A negative time to add
and a negative or infinite duration throw `IllegalArgumentException`; on builds with world clocks,
so does a world without one, such as the nether. The `defaultClock` filter below needs such a
build too.

```kotlin
val result = api.skipTimeSmoothly(world, SkipOperations.NEXT_SUNRISE, duration = 5.seconds)

coroutineScope {
    server.worlds
        .filter { world -> world.defaultClock != null }
        .map { world -> async { api.skipTimeSmoothly(world, SkipOperations.NEXT_DAY) } }
        .awaitAll()
}
```
