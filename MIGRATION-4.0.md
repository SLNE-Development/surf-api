# Migrating to surf-api 4.0.0

This guide is for maintainers of code built on surf-api 3.x: Paper, Velocity and Minestom plugins,
Minestom servers, standalone programs, microservices and libraries such as surf-transaction and
surf-rabbitmq. Each section names a change and what it asks of your code or build. Section 21 sums
up the work as a checklist.

4.0.0 breaks binary and source compatibility. Recompile every plugin against it: a plugin compiled
against 3.x does not link.

surf-api 4.0 builds on Spring Framework: every plugin gets its own Spring application context, and
surf-api's services are beans of a root context above it. Sections 8, 9 and 15 to 17 cover what that
means for plugin code. For the design and the reasons behind it, see
[docs/spring-migration.md](docs/spring-migration.md).

surf-nats, surf-redis, surf-database-r2dbc and surf-microservice live in this repository under
`infra/` and release with surf-api; see section 13.

---

## 1. The group is unchanged

`dev.slne.surf.api`, as before. Only artifact ids and versions move.

## 2. Most consumers keep their coordinate

Every module was split into an `-api` part (contracts, what you compile against) and an `-impl`
part (what runs). Six **aggregate** artifacts publish under the names the old modules had and
export the parts:

| Keep writing | to get |
|---|---|
| `surf-api-core` | `surf-api-core-api` and `surf-api-config-api` |
| `surf-api-paper` | `surf-api-paper-api` |
| `surf-api-minestom` | `surf-api-minestom-api` |
| `surf-api-velocity` | `surf-api-velocity-api` |
| `surf-api-minestom-server` | `surf-api-minestom-impl` |
| `surf-api-standalone` | `surf-api-standalone-impl` |

If your build file names one of these six, it needs no change for the rename.

The surf Gradle plugins add these coordinates at their own version: plugin `4.0.0` adds
`surf-api-paper:4.0.0`, never a range, so plugin and api move together. Published surf-api modules
likewise declare fixed versions, never `+` or `4.+`.

**Pin every build that is not migrated yet.** The 3.x plugins request the api with the dynamic
version `+`, which resolves the newest release, and they do so in more than one place: the platform
dependency, and `surf-api-standalone` on the test runtime of the core plugin. Such a build
therefore compiles against 4.0.0, even with the plugin pinned. For a build that is not migrated
yet, apply each surf Gradle plugin at an exact 3.x version instead of `+`, and give every dynamic
request a fixed version in the build script:

```kotlin
configurations.configureEach {
    resolutionStrategy.eachDependency {
        if (requested.group == "dev.slne.surf.api" && requested.version == "+") {
            useVersion("3.52.3")
        }
    }
}
```

Use the 3.x release you build against, and remove the block when the project moves to 4.x.

The four `-api` aggregates export only the api part. Code that loads an implementation class at
runtime, by reflection or in a test, needs the matching `-impl` coordinate on its classpath.

## 3. Coordinates that changed and are **not** aliased

These were renamed with no relocation POM behind them. A build file naming one of these fails to
resolve with "not found" and no hint at the new name.

| Old artifact | New artifact |
|---|---|
| `surf-api-core-server` | `surf-api-core-impl` |
| `surf-api-paper-server` | `surf-api-paper-impl` |
| `surf-api-velocity-server` | `surf-api-velocity-impl` |
| `surf-api-paper-nms-common` | `surf-api-paper-nms-api` |
| `surf-api-shared-public` | `surf-api-annotations` |
| `surf-api-shared-internal` | `surf-api-internal` |
| `testFixtures("dev.slne.surf.api:surf-api-microservice-reliability")` | `surf-api-microservice-reliability-testing` |

If you depended on any of these directly, you were depending on an implementation module. Prefer
the matching aggregate from section 2, and use an `-impl` coordinate only where you need the
implementation itself.

The `testFixtures(...)` row is the exception: the test-fixtures variant is replaced by the
`surf-api-microservice-reliability-testing` module, which the surf microservice Gradle plugin
adds to `testImplementation` for you.

`surf-api-paper-nms-v1-21-11` is removed without a replacement. surf-api 4.0 ships NMS bindings for
Minecraft 26.1, 26.2 and 26.3 only; a server older than 26.1 fails surf-api's bootstrap.

## 4. The Minestom feature artifacts were renamed, without aliases

The eight Minestom server features moved from `surf-api-minestom-server-<feature>` to
`surf-api-minestom-<feature>-impl`. 4.0 publishes no relocation POM for the old names, so a build
file that names one fails to resolve it:

`bootstrap`, `console`, `luckperms`, `npc`, `player-visibility`, `plugins`, `signed-chat`,
`spark`.

You do not normally name these at all: the `withXxx()` calls in the Gradle block
`surfMinestomServerApi { }` put the features you ask for on the class path.

Feature settings were also renamed or removed, and the LuckPerms and spark data folders moved:

- `withNpcLib()` is `withNpc()`, in `surfMinestomServer { }` and in `surfMinestomServerApi { }`.
- The settings receivers `SignedChatSettings` and `PlayerVisibilitySettings` are
  `SignedChatFeatureBuilder` and `PlayerVisibilityFeatureBuilder`, like those of the other features.
  A lambda passed to `withSignedChat { }` or `withPlayerVisibility { }` compiles unchanged.
- `ConsoleFeatureBuilder.onShutdown` is `onInterrupt`. It replaces what the console does when it
  asks the server to stop. `onShutdown { }` in `surfMinestomServer { }` keeps its name and still
  adds a hook that runs after the stop.
- `PluginsFeatureBuilder.directory` is gone. The plugins directory is the `surf.minestom.plugins`
  system property, or `plugins` when it is not set; set the property instead, so that the
  bootstrap, surf-api and every feature use the same directory.
- The LuckPerms and spark data folders default to `luckperms` and `spark` inside that directory, so
  the property moves them too. They used to be `plugins/luckperms` and `plugins/spark` whatever the
  property said. A server that sets the property moves those two folders into its plugins
  directory, or keeps them with `dataDirectory` in `withLuckPerms { }` and `withSpark { }`.

## 5. Added artifacts

| Artifact | What it is |
|---|---|
| `surf-api-registry-keys` | The four generated key holders (`BlockTypeKeys`, `ItemTypeKeys`, `SoundKeys`, `VanillaAdvancementKeys`) that used to sit inside `surf-api-core` and only change with the Minecraft version. A separate module, so a core change does not recompile them. All four are Kotlin `object`s with `@JvmField` keys now: `BlockTypeKeys.STONE` reads as before, and the fields keep their `public static final Key` descriptors. |
| `surf-api-spring-api` | The contracts a plugin writes its beans against: `SurfLifecycle`, `SurfBootstrapLifecycle`, `ContextPhaseListener`, `@PluginApi`, `@BootstrapComponent` and `@ConditionalOnPlugin`, and the exceptions `PluginContextException` and `ContextFailureAnalyzedException`. Exports `spring-context`. |
| `surf-api-spring-impl` | The context manager behind the root, import and plugin contexts. Every public declaration carries `@InternalSurfApi`. |
| `surf-api-standalone-testing` | Starts surf-api's standalone runtime once per test JVM; see section 13. |
| `surf-api-bom` | A platform BOM listing every published artifact at one version. Prefer importing it over pinning versions one by one. |
| `surf-api-inventory-api` | The platform-neutral half of the inventory framework: view settings, header geometry, text alignment, the container component base and the DSL markers. Paper and Minestom each carried their own copy; see section 12. |
| `surf-api-common-api` | The shared base `surf-api-core` grew around: `util` (including `logger`), `math`, `random`, `font`. Nothing in it names anything else of surf-api's, so every other domain can depend on it. |
| `surf-api-serialization-api` | The kotlinx-serialization serializers: `SurfSerializerModule`, the Adventure serializers, the JDK ones (UUID, dates, IP, numbers) and the SpongePowered math ones. |
| `surf-api-config-api` | The configuration surface: `@SurfConfig`, `ConfigHandle`, `ConfigHandles`, `configHandle` / `surfConfig`, the 23 constraint annotations, the helper types and the migrations. |
| `surf-api-config-impl` | The `ConfigHandle` registration for plugin contexts. |
| `surf-api-messages-api` | The text surface: `Colors`, `CommonComponents`, the `buildText` / `sendText` builders, the colour palettes, the message bundles, pagination, the configured MiniMessage instance, the action bar and `Rarity`. |
| `surf-api-event-api` | `SurfEventBus` and the event contracts: `SurfEvent`, `SurfSyncEvent`, `SurfAsyncEvent`, `SurfCancellableEvent`, `@SurfEventHandler`, `SurfEventPriority`. |
| `surf-api-nbt-api` | The Adventure binary-tag surface: `CollectionBinaryTag` and `FastCompoundBinaryTag`. |
| `surf-api-reflection-api` | `@ReflectionProxy` interfaces and `reflectionProxy<T>()` (section 20). Separate from nbt: they share no import, and a consumer of the NMS layer should not need a tag module to get a reflection proxy. |
| `surf-api-command-api` | What all three platforms' command layers share: `CommandRegistrar`, `CommandExceptionBuilder` and the types of the Brigadier command DSL, such as `CommandArgumentType`, `SurfCommandContext` and `fail`. It names no CommandAPI type, so Paper, Velocity, Minestom and standalone all see it. A module of its own, so that a plugin pulling in the colour palette does not also get CommandAPI on its compile classpath. |
| `surf-api-command-upstream` | The helpers bound to upstream CommandAPI: `SurfCommandUtil`, `WrapperCommandExceptionComponent`, `CommandMessageFactory` and the `awaiting` / `awaitingOrNull` helpers of `SuspendArgumentHelper`, in their old packages. `surf-api-paper-api` and `surf-api-velocity-api` export it, so only Paper and Velocity see these types and `commandapi-core`. Minestom and standalone have no upstream CommandAPI, so a reference to one of these types there fails to compile instead of failing with `NoClassDefFoundError`. |
| `surf-api-luckperms-api` | `SurfLuckPerms` and the LuckPerms extensions. A module of its own for the same reason. |
| `surf-api-nats-testing` | `NatsTesting`, the factories for what a test cannot build through the `@InternalNatsApi` constructors: `callTimeoutException`, `noRespondersException`, `eventContext` and `persistentContext`. A context is a coroutine context element, so a test runs the code under test in `withContext(context)`. The surf Gradle plugin adds the module to `testImplementation` of every project that applies `dev.slne.surf.api.gradle.nats` next to a surf-api platform plugin, unless `testing { enabled = false }`. |
| `surf-api-microservice-reliability-testing` | `TransactionalHandlerFixture` and `PublishedTransactionalEvent`, with a tracked ABI dump. They were the `test-fixtures` variant of `surf-api-microservice-reliability`, which no longer exists; `surf-api-microservice-reliability` now exposes `ActiveOperation`, `PendingEvent` and the `TransactionalEvents` constructor as `@InternalMicroserviceApi` to the new module. The surf Gradle plugin adds it to `testImplementation` next to `surf-api-microservice-reliability`, unless the platform extension sets `testing { enabled = false }`. Projects that named the old variant: see section 3. |
| `surf-api-npc-api` | The shared NPC API: `SurfNpcs`, `Npc` and their settings, without a platform type. `surf-api-paper` exports it, surf-api's Paper plugin provides every plugin its own `SurfNpcs` bean, and the Paper extensions are in `dev.slne.surf.api.paper.npc`. |

**You do not name these in a build file, except `surf-api-standalone-testing` and the shared module
of a Paper plus Velocity plugin (below).** Every coordinate that carried these types before
re-exports them, so `surf-api-core`, `surf-api-paper`, `surf-api-minestom`, `surf-api-velocity`,
`surf-api-standalone` and `surf-api-minestom-server` all resolve them unchanged. What *did* change
is which package a type lives in; see section 6. The exception is `surf-api-command-upstream`: only
`surf-api-paper` and `surf-api-velocity` carry it, so `SurfCommandUtil`,
`WrapperCommandExceptionComponent`, `CommandMessageFactory` and the `awaiting` helpers no longer
resolve on Minestom or standalone. They never worked there: they compiled and then failed with
`NoClassDefFoundError`, because neither platform ships CommandAPI. `surf-api-core-api` and
`surf-api-messages-api` also stop exporting `commandapi-core`, so `surf-api-core` no longer carries
it on the compile classpath, and neither does a project that depends on `surf-api-messages-api`
alone. Paper and Velocity get it through `surf-api-command-upstream`, and their plugins compile
unchanged. Minestom and standalone never carried it: their `exclude` blocks are gone because nothing
exports it to them any more.

Brigadier moves with the command DSL. `surf-api-messages-api` no longer exports it.
`surf-api-command-api`, and with it `surf-api-core-api`, exports `com.mojang:brigadier` 1.3.10 at
compile scope, because the DSL names Brigadier's types. Paper, Velocity and Minestom bring a
Brigadier at runtime, and the standalone runtime now ships it too.

On Velocity, that Brigadier is Velocity's own fork in the same packages, so
`surf-api-velocity-api` and the Velocity Gradle plugin leave `com.mojang:brigadier` off every class
path of a Velocity project. Code that uses something only Mojang's Brigadier has, such as
`ContextChain`, does not compile there.

Every module that applies `dev.slne.surf.api.gradle.core` loses `surf-api-command-upstream` as well.
That is the shared module of a Paper plus Velocity plugin: it compiled against these types before
and ran because the plugin loads it on Paper or Velocity. A shared module that uses
`SurfCommandUtil`, the `awaiting` helpers or CommandAPI types either moves that code into its
platform module or calls `withSurfCommandUpstream()`, which adds the module at `compileOnly` in the
version of the Gradle plugin:

```kotlin
surfCoreApi {
    withSurfCommandUpstream()
}
```

## 6. `surf-api-core` was cut into domains, so some packages moved

The artifacts are in section 5 and need no build-file change. The package prefixes do:

| Old package | New package |
|---|---|
| `dev.slne.surf.api.core.util.…` | `dev.slne.surf.api.common.util.…` |
| `dev.slne.surf.api.core.math.…` | `dev.slne.surf.api.common.math.…` |
| `dev.slne.surf.api.core.random.…` | `dev.slne.surf.api.common.random.…` |
| `dev.slne.surf.api.core.font.…` | `dev.slne.surf.api.common.font.…` |
| `dev.slne.surf.api.core.serializer.…` | `dev.slne.surf.api.serialization.…` |
| `dev.slne.surf.api.core.messages.…` | `dev.slne.surf.api.messages.…` |
| `dev.slne.surf.api.core.minimessage.…` | `dev.slne.surf.api.messages.minimessage.…` |
| `dev.slne.surf.api.core.actionbar.…` | `dev.slne.surf.api.messages.actionbar.…` |
| `dev.slne.surf.api.core.config.…` | `dev.slne.surf.api.config.…` |
| `dev.slne.surf.api.core.server.config.…` | `dev.slne.surf.api.config.impl.…` |
| `dev.slne.surf.api.core.event.…` | `dev.slne.surf.api.event.…` |
| `dev.slne.surf.api.core.nbt.…` | `dev.slne.surf.api.nbt.…` |
| `dev.slne.surf.api.core.reflection.…` | `dev.slne.surf.api.reflection.…` |
| `dev.slne.surf.api.core.command.…` | `dev.slne.surf.api.command.…` |
| `dev.slne.surf.api.core.luckperms.…` | `dev.slne.surf.api.luckperms.…` |
| `dev.slne.surf.api.core.rarity.Rarity` | `dev.slne.surf.api.messages.rarity.Rarity` |
| `dev.slne.surf.api.core.algorithms.…` | `dev.slne.surf.api.common.algorithms.…` |
| `dev.slne.surf.api.core.invoker.…` | `dev.slne.surf.api.common.invoker.…` |
| `dev.slne.surf.api.core.environment.…` | `dev.slne.surf.api.config.environment.…` |
| `dev.slne.surf.api.core.inventory.framework.internal.…` | `dev.slne.surf.api.inventory.framework.internal.…` |

The subpackage and every type name are unchanged; only the prefix is. The two that account for
most of the edits are `logger()`, at `dev.slne.surf.api.common.util.logger`, and the text builders
`buildText` / `sendText` with `Colors`, under `dev.slne.surf.api.messages.adventure` and
`dev.slne.surf.api.messages`.

**Two cases are not a prefix rewrite:**

- `dev.slne.surf.api.core.collection` and `dev.slne.surf.api.core.api.collection` have no
  successor package. They held only `TransformingObjectSet` and `TransformingSet2ObjectSet`,
  which were removed (section 20).
- `dev.slne.surf.api.core.serializer.NbtOps` was removed together with DataFixerUpper; see
  section 19.

**One move changes what an aggregate resolves.** The eight `framework.internal` files went
*downstream*, into `surf-api-inventory-api`, so `surf-api-core`, `surf-api-velocity` and
`surf-api-standalone` no longer carry them. `surf-api-paper`, `surf-api-minestom` and
`surf-api-minestom-server` still do. Every public declaration in them carries `@InternalSurfApi`.
`DefaultFontWidths`, `ShiftGlyphs` and `TextAlignmentMath` are pure Adventure text measurement, so a
Velocity or standalone plugin that opted in could call `DefaultFontWidths.advances` or
`appendShiftedComponent`; such a call no longer resolves.

There are no deprecated typealiases in the old packages: an import that names one fails to resolve.
The compiler lists every one of them, so the migration is "compile, follow the unresolved
references", and it touches only `import` lines, never a build file.

## 7. fastutil is gone

**This is the change most likely to touch your code.**

surf-api no longer exposes or exports [fastutil]. Its public signatures use the JDK
collection types, and the helper bridge `fast-util-util.kt`, with 1 096 functions such as
`toObjectList` and `toInt2ObjectMap`, was deleted.

fastutil is not on your compile classpath through surf-api or the surf Gradle plugins, so no
repository picks it up by accident.

What to do:

| If your code has | Write instead |
|---|---|
| `ObjectArrayList<T>`, `ObjectList<T>` | `ArrayList<T>`, `List<T>` |
| `Object2ObjectOpenHashMap`, `Object2ObjectMap` | `HashMap`, `Map` |
| `ObjectOpenHashSet`, `ObjectSet` | `HashSet`, `Set` |
| `Int2ObjectOpenHashMap` | `HashMap<Int, V>` |
| `IntArrayList`, `IntList`, `IntSet` | `ArrayList<Int>`, `List<Int>`, `Set<Int>` |

The `to…` converters (`toObjectList()`, `toObjectSet()`, `toMutableObjectList()`,
`toMutableObjectSet()`) turned their receiver into a fastutil collection and copied any JDK
receiver. The `toObject…` forms returned an unmodifiable collection for a JDK receiver. So do not
delete the call: the result would alias the source, show its later changes and let you mutate it.
Replace each converter with its stdlib counterpart, on every `Iterable`, `Sequence` and array
receiver:

| Removed converter | Write instead |
|---|---|
| `toObjectList()` | `toList()` |
| `toObjectSet()` | `toSet()` |
| `toMutableObjectList()` | `toMutableList()` |
| `toMutableObjectSet()` | `toMutableSet()` |

On a fastutil map, `toObjectList()` and `toMutableObjectList()` returned the entries as a list of
pairs. The stdlib has no `Map.toMutableList()`: write `map.toList()` or
`map.toList().toMutableList()`.

If you have measured a hot path that needs a primitive-specialised collection, declare
`it.unimi.dsi:fastutil` in that module yourself. It is not inherited from surf-api.

### The factory helpers and `freeze()`

The factory helpers build a new collection, so there is no call to delete. The tables below list
the 16 that downstream projects use, with their replacements. The helpers for the other element
types follow the same mapping. The first table maps to the stdlib:

| Removed helper | Write instead |
|---|---|
| `mutableObjectSetOf(a, b)` | `mutableSetOf(a, b)` |
| `mutableObjectListOf(a, b)` | `mutableListOf(a, b)` |
| `mutableObject2ObjectMapOf(a to b)` | `mutableMapOf(a to b)` |
| `objectSetOf(a, b)` | `setOf(a, b)` |
| `objectListOf(a, b)` | `listOf(a, b)` |
| `objectListOfNotNull(a, b)` | `listOfNotNull(a, b)` |
| `object2ObjectMapOf(a to b)` | `mapOf(a to b)` |
| `emptyObjectSet()` | `emptySet()` |
| `emptyObjectList()` | `emptyList()` |

Several helpers also had a capacity overload, an `Iterable` overload or both, which the table does
not show. Do not map them by name alone: `mutableSetOf(players)` is a set with one element, the
collection. The capacity overload becomes the constructor, and the `Iterable` overload becomes a
conversion. The last row is the related helper `mutableObjectListOfNotNull`:

| Removed overload | Write instead |
|---|---|
| `mutableObjectSetOf(16)` | `HashSet<T>(16)` |
| `mutableObjectListOf(16)` | `ArrayList<T>(16)` |
| `mutableObject2ObjectMapOf(16)` | `HashMap<K, V>(16)` |
| `mutableObjectSetOf(iterable)` | `iterable.toMutableSet()` |
| `mutableObjectListOf(iterable)` | `iterable.toMutableList()` |
| `objectSetOf(iterable)` | `iterable.toSet()` |
| `objectListOfNotNull(iterable)` | `iterable.filterNotNull()` |
| `mutableObjectListOfNotNull(iterable)` | `iterable.filterNotNull().toMutableList()` |

The primitive variants map to the same stdlib factories, which box the values. A JDK map returns
`null` for a missing key where fastutil returned the default (`0`, `false`), and it has no
`getInt`, `getBoolean` or `addTo`: write `map[key] ?: 0`, `getOrDefault` or `merge` instead. The
overloads above map the same way, so `mutableLongListOf(iterable)` becomes
`iterable.toMutableList()`:

| Removed helper | Write instead |
|---|---|
| `mutableObject2IntMapOf(a to 1)` | `mutableMapOf(a to 1)` |
| `mutableObject2BooleanMapOf(a to true)` | `mutableMapOf(a to true)` |
| `object2IntMapOf(a to 1)` | `mapOf(a to 1)` |
| `object2FloatMapOf(a to 1f)` | `mapOf(a to 1f)` |
| `mutableDoubleListOf(1.0, 2.0)` | `mutableListOf(1.0, 2.0)` |
| `mutableLongListOf(1L, 2L)` | `mutableListOf(1L, 2L)` |

To keep the unboxed type, declare fastutil in your module as described above and construct it
directly: `Object2IntOpenHashMap`, `Object2BooleanOpenHashMap`, `DoubleArrayList` or
`LongArrayList`. Each constructor accepts a map, collection or array to copy from.

`freeze()` returned an unmodifiable view of a set, list or map. A view keeps showing later changes
of the source, and so does a `Collections.unmodifiable*` view. Take a copy when nobody should see
those changes:

| `freeze()` on a | As a view | As a copy |
|---|---|---|
| `Set` | `Collections.unmodifiableSet(set)` | `set.toSet()` |
| `List` | `Collections.unmodifiableList(list)` | `list.toList()` |
| `Map` | `Collections.unmodifiableMap(map)` | `map.toMap()` |

### The one feature that is removed, not translated

surf-api's config serializers covered **39 fastutil map types**. Those serializers are gone. A
`@ConfigSerializable` class with a field typed as a fastutil map is no longer serialisable and
fails on load. Change such a field to the JDK map, `Map<K, V>`, which Configurate handles.

### Where fastutil stays

These modules keep it on the **compile** classpath only, so it never reaches yours:

- the three `surf-api-paper-nms-v*` modules, for `CreativeOrderComparator`: one map is keyed
  through Paper's own `ItemStackLinkedSet.TYPE_AND_TAG` hash strategy and one through reference
  identity, and the JDK has no equivalent for either.
- `surf-api-paper-impl`, for the primitive-typed collections of the visualizer.
- `surf-api-minestom-impl`, because a mixin `@Shadow` of a Minestom field typed
  `Int2ObjectSyncMap` has to name that exact type to match.
- `surf-api-paper-nms-v26-1`, `-v26-2` and `-v26-3` for a second reason: `@ReflectedField` looks
  a field up through a `VarHandle`, which matches on the field's *exact declared type*. The server holds
  `LastSeenMessagesValidator.trackedMessages` as `ObjectList`, so the accessor declares that type;
  `MutableList` would make the lookup throw `NoSuchFieldException` in a static initialiser and stop
  surf-api from starting. The NMS version modules are implementation modules with no ABI dump, so
  the type reaches no published artifact.

[fastutil]: https://fastutil.di.unimi.it/

## 8. Service lookups were replaced by Spring beans

The service-loader lookup `requiredService<T>()` is gone. surf-api's services are beans of
surf-api's **root** Spring context, and your plugin's beans receive them by constructor injection.
Every injectable surf-api type carries `@SurfApiBean`, which is meta-annotated with `@Component`, so
the IDE knows it as a bean and suggests it as a constructor parameter.

### The static accessors are internal

In 3.x, many api interfaces declared `companion object : Foo by service`, so `Foo.doThing()` and
`Foo.INSTANCE` reached the service from anywhere. In 4.0 these companions either no longer exist
or carry an `instance` property annotated `@InternalSurfApi`. That annotation is an
opt-in at error level: plugin code that reads the property does not compile. `@InternalSurfApi`
declarations may change in any release. `@PublishedSurfApi` marks the few internal declarations
that surf-api's public `inline` functions call; plugins must not call them either, but they stay
binary compatible, so plugins compiled against those inline functions keep working. Declare the interface
as a constructor parameter of a bean instead:

```kotlin
@Service
class Highlighter(private val glowing: SurfGlowingApi) {
    fun highlight(target: Entity, viewer: Player) = glowing.makeGlowing(target, viewer)
}
```

Code that is not a bean, such as an `object` or a top-level function, gets the service from a bean
that injects it, for example as a parameter.

The following table lists the 3.x accessors and what to inject instead. Each injected type is a bean
of surf-api's root context and resolves in every plugin context. Paper's bootstrap context is the
exception: it sees only surf-api's bootstrap components (section 15).

| 3.x accessor | 4.0 |
|---|---|
| `SurfApiCore.instance` and the other delegated calls | Inject `SurfApiCore`, or the platform type `SurfApiPaper` or `SurfApiVelocity`. |
| `SurfApiCore.getPlayer(…)` (`Any?`) and the override `SurfStandaloneApiImpl.getPlayer(…)` | Internal to surf-api. Ask the platform for the typed player: `Bukkit.getPlayer(uuid)` on Paper, `ProxyServer.getPlayer(uuid)` on Velocity, `ConnectionManager.getOnlinePlayerByUuid(uuid)` on Minestom. |
| `SurfApiPaper.INSTANCE`, `SurfApiVelocity.INSTANCE` | Inject `SurfApiPaper` or `SurfApiVelocity`. |
| `SurfConfigApi.instance`, `surfConfigApi` | Removed with `SurfConfigApi`. Declare the file with `@SurfConfig` or open it with `ConfigHandles.open` (section 17). |
| `surfSpongeConfigSerializers` | Removed. Declare each serializer as a `@SurfConfigSerializer` class (section 17). |
| `SurfEventBus.INSTANCE`, `SurfEventBus.registerListeners(…)` and the other delegated calls | Inject `SurfEventBus`, or annotate methods of a bean with `@SurfEventHandler` (section 17). `call()` on an event is unchanged. |
| `SurfEventBus.registerHandler`, `registerAsyncHandler`, `on` and `onAsync`, which returned an untyped `Any` that only `unregisterListeners(token)` took back | They return a `SurfEventSubscription`. `unsubscribe()` or `close()` removes exactly that handler, and a second call does nothing. `unregisterListeners` is for the objects passed to `registerListeners`; given a subscription it removes nothing. Recompile plugins built against 3.x. |
| `SurfReflection.INSTANCE`, `surfReflection` | Removed with `SurfReflection`. Inject the `@ReflectionProxy` interface or call `reflectionProxy<T>()` (section 20). |
| `ActionBarService.instance` | Removed. Call the `Audience.sendActionBar(…)` extension, or inject `ActionBarService`. |
| `InternalPaginationBridge.INSTANCE` | Internal to surf-api; no replacement. |
| `InternalNbtBridge.INSTANCE` | Removed. `CompoundBinaryTag.fast()` no longer needs a bean. |
| Paper: `SurfGlowingApi`, `SurfPaperPacketApi`, `SurfPaperVisualizerApi`, `TickThreadGuard` | Inject the interface. |
| Paper: `SurfPaperPacketListenerApi` and `SurfPaperNmsBridge`, with their `instance` accessors | Removed with the packet listeners. Annotate a method of a bean with `@PacketHandler`, or inject `SurfPaperPacketListeners` (section 20). |
| Paper: `SurfPaperPAPIHook.instance` | Inject `SurfPlaceholderHook`, the new name of the interface (section 17). |
| Paper: `BlockPdcProvider.INSTANCE` | Call the `Block.pdc()` extension, or inject `BlockPdcProvider`. |
| Paper NMS: `SurfPaperNmsCommonBridge`, `SurfPaperNmsCommandArgumentTypesBridge`, `SurfPaperNmsEntityBridge`, `SurfPaperNmsGlowingBridge`, `SurfPaperNmsItemBridge`, `SurfPaperNmsLootTableBridge`, `SurfPaperNmsNbtBridge`, `SurfPaperNmsPlayerBridge`, `SurfPaperNmsPortalBridge`, `SurfPaperNmsStatsBridge`, `SurfPaperNmsPacketBridges`, `SurfPaperNmsBlockPackets`, `SurfPaperNmsSpawnPackets`, `SurfPaperNmsPlayerChatPackets`, `SurfPaperNmsPlayerPackets`, `SurfPaperNmsPlayerToastPackets` | Inject the interface. |
| Paper: `SurfSidebarFactory.INSTANCE` | Call `sidebar(plugin) { }`, `autoUpdatingSidebar(plugin) { }` or `globalSidebar(plugin) { }`. |
| Paper: `SurfScoreboardApi.INSTANCE` | Removed with the scoreboard API; see section 18. |
| Paper and Minestom: `ViewFrameAccessor.INSTANCE`, the top-level `viewFrame` | Inject `ViewFrame` (`me.devnatan.inventoryframework.ViewFrame`) or `ViewFrameAccessor`. The extension functions of the inventory framework, such as `register()`, keep working. |
| Minestom: `ChatSessionHolder.fromPlayer(…)`, `ChatSessionHolder.fromUuid(…)`, `ChatSessionHolder.installProvider(…)` and `ChatSessionHolder.Provider` | Inject `SignedChat` and call `holder(player)` or `holder(uuid)`, or read `player.chatSessionHolder`. The bean exists on every server; without `withSignedChat()` the lookups return `null`. `ChatSessionHolder` is `@ApiStatus.NonExtendable`. |
| Minestom: the `PlayerVisibility` object (`updateViewerRule`, `isLimited`, `isManaged`) and `PlayerVisibility.installProvider(…)` | Inject `PlayerVisibility`, now an interface; it exists on every server and forwards to the player's own viewer rule without `withPlayerVisibility()`. `PlayerVisibilityFeature` no longer exposes `updateViewerRule`, `refreshViewerRule`, `isLimited` and `isManaged`. |
| Minestom: the `PlayerLimit` object (`maxPlayers`, `playerCount`, `isFull`) | Inject `PlayerLimit`, now an interface. A server sets the limit with `maxPlayers` in `surfMinestomServer { }`. |
| Minestom: `SurfMinestomServer.instance` | Internal. Keep the `SurfMinestomServer` that `surfMinestomServer { }` returns and pass it on, or inject `SurfMinestomServer` into a bean. |
| Minestom: `MinestomPermissions` (`provider`, `permissionValue`, `hasPermission`, `installProvider(…)`) | Internal. Call the extensions `sender.hasPermission(permission)` and `sender.permissionValue(permission)`, and install a `PermissionProvider` with `permissions(provider)` in `surfMinestomServer { }`. |
| Minestom: overrides of `SurfMinestomPlayer.updateViewerRule(…)` and `updateViewableRule(…)` | The four methods are final. A subclass that overrides one no longer compiles; the player visibility feature owns both rules. Restrict what a player sees through `PlayerVisibility.updateViewerRule(player, predicate)`. |
| Minestom: `net.minestom.server.entity.AutomaticPlayerVisibility` of the player visibility module | Internal to the module; no replacement. |
| `SurfComponentApi`, `surfComponentApi` | Removed; see section 9. |
| `LuckPermsAccess.luckperms`, `getUser`, `loadUser`, `getOrLoadUser` | Inject `SurfLuckPerms` (`luckPerms`, `getUser`, `loadUser`, `getOrLoadUser`, `prefix`, `suffix`, `metaValue`), or inject `LuckPerms` itself as `ObjectProvider<LuckPerms>` or a `@Lazy` parameter: LuckPerms enables after the root context is built. Outside a bean, call `uuid.getLuckPermsUserOrNull()`, `uuid.getLuckPermsUser()` or `uuid.loadLuckPermsUser()`. On Minestom `SurfLuckPerms` is a root bean when the server build includes the LuckPerms feature module (Gradle `withLuckPerms()`), and its members throw until the runtime feature has loaded; the `LuckPerms` bean exists only between feature load and disable. Without the module, inject `ObjectProvider<SurfLuckPerms>`. |

`PluginManager.instance` on Minestom stays public.

### What else changed

- **`@AutoService` does not publish an implementation to surf-api.** surf-api asks Spring, not
  `ServiceLoader`. If you registered an implementation of a surf-api interface through
  `@AutoService` and expected surf-api to find it, make it a bean instead.
- **A service is available once surf-api's root context runs.** surf-api builds the root context
  before any plugin loads. Code that runs during surf-api's own class initialisation, before the
  root context exists, gets an `IllegalStateException` saying that surf-api's root context has not
  been started yet.
- **Bean metadata is not generated at build time.** No `META-INF/surf-api/beans/` index is
  written. Spring finds a plugin's beans by scanning its jar;
  see section 15.

## 9. The component framework was replaced by Spring beans

**If your plugin has classes implementing `SurfComponent`, this is the change that costs the most
work.** The 3.x component framework is gone, and a plugin's classes are Spring beans. Use Spring's
own annotations:

| 3.x | 4.0 |
|---|---|
| `dev.slne.surf.api.shared.api.component.types.Service`, `.Repository` | `org.springframework.stereotype.Service`, `.Repository` (or `@Component`) |
| `…shared.api.component.SurfComponentMeta` | Meta-annotate your own annotation with `@Service` or `@Component`. |
| `…shared.api.component.SurfComponent` with `load`, `enable`, `disable` | `dev.slne.surf.api.spring.SurfLifecycle` with `onLoad`, `onEnable`, `onDisable`; on Paper also `SurfBootstrapLifecycle.onBootstrap` |
| `…shared.api.component.Priority` | `@Order` for the order of the lifecycle hooks; `@Primary`, `@Fallback` or `@Qualifier` to choose between candidates for injection |
| `…shared.api.component.processor.ComponentPostProcessor` | Spring's `BeanPostProcessor` |
| `…shared.api.component.condition.ComponentCondition` and `@ConditionalOn` | Spring's `Condition` with `@Conditional` |
| `ConditionalOnEnvironment`, `ConditionalOnProductionEnvironment`, `ConditionalOnDevelopmentEnvironment` | Spring's `@Profile`. surf-api activates no profile and does not read `SURF_ENVIRONMENT`; set `-Dspring.profiles.active=production` or `SPRING_PROFILES_ACTIVE` on the server JVM. |
| `ConditionalOnProperty` | Boot's `@ConditionalOnProperty`; see the example after this table. It reads system properties and environment variables, where the 3.x annotation read `properties.yml`. |
| `DependsOnPlugin` | `@ConditionalOnPlugin` from `dev.slne.surf.api.spring`. Repeat it once per required plugin; several names in one annotation are alternatives. |
| `DependsOnOnePlugin` | One `@ConditionalOnPlugin` with every name: it holds when any of them is installed. |
| `DependsOnClass`, `DependsOnClassName` | Boot's `@ConditionalOnClass`; `name = [...]` takes a class that may be missing. |
| `DependsOnComponent` | A constructor parameter. A required parameter fails the start when no bean provides it; a nullable one (`T?`) or `ObjectProvider<T>` makes it optional. |
| `ConditionalOnMissingComponent` | `@Fallback` on the default bean, or `@Primary` on the bean that should win |
| `SurfComponentApi`, `surfComponentApi`, `AbstractComponent`, `ComponentService` | Nothing. surf-api builds and drives the plugin's context itself. |
| `surfComponentApi.load(this)`, `.enable(this)`, `.disable(this)`; on Velocity with the plugin's `PluginContainer` | Delete the calls. The platform base class of the main class drives the plugin's context; see section 15. |

The plugin contexts on Paper, Velocity and Minestom run Spring Framework without a Spring Boot
application, and every runtime ships `spring-boot` and `spring-boot-autoconfigure`. Boot's
conditions, such as `@ConditionalOnProperty`, `@ConditionalOnClass` and `@ConditionalOnMissingBean`,
work there; see "Spring Boot conditions" in section 15. A property condition looks like this:

```kotlin
@Service
@ConditionalOnProperty(name = ["shop.feature"], havingValue = "true")
class ShopFeature : SurfLifecycle
```

There is no property source per plugin and no `application.yml`; the settings of a plugin belong in
a `@SurfConfig` class (section 17).

A bean that uses the API of an optional plugin goes into an adapter guarded by
`@ConditionalOnPlugin`. Spring evaluates the condition without loading the class, so the adapter's
reference to the missing plugin never fails. The rest of the plugin injects the adapter's
interface as a nullable type:

```kotlin
interface Placeholders {
    fun register()
}

@Service
@ConditionalOnPlugin("PlaceholderAPI")
class PlaceholderApiPlaceholders : Placeholders {
    override fun register() { /* calls PlaceholderAPI */ }
}

@Service
class Hud(private val placeholders: Placeholders?)
```

Three differences are not renames and need a decision:

- **A bean declares its dependencies in its constructor.** A component that reached for a
  collaborator through a service lookup takes it as a constructor parameter instead, and Spring
  orders the graph. For the parameter shapes, see `.claude/skills/surf-api-components/`.
- **The phases do not chain.** `AbstractComponent.enable()` ran `load()` first if it had not run.
  surf-api runs every bean's `onLoad`, then every bean's `onEnable`, each in the order in which the
  beans finished initialising, which puts a bean's dependencies first. `onDisable` runs in reverse.
  Move work that relied on the chaining into the phase it belongs to.
- **Hooks block the platform thread.** On Paper, `onLoad`, `onEnable` and `onDisable` run on the
  main thread and block it. A hook may wait for work on the injected `PaperDispatchers.main`,
  which the blocked phase runs itself; it must not wait for a task handed to the Bukkit scheduler
  directly, or on Folia for region or entity work. Constructors and `@PostConstruct` only wire
  objects.

A plugin's beans see surf-api's beans and the beans its direct surf-plugin dependencies export;
surf-api never sees the plugin's beans. To export a bean to other plugins, implement an interface
annotated with `@PluginApi` in the plugin's api module; see section 15. `local/paper-plugin-test`
is a working example, conditions included: `PaperPluginMain.kt`, `TestPluginLifecycle.kt` and the
`hook` package.

## 10. `runServer` was removed

The `runServer` task is gone, along with the `xyz.jpenilla.run-paper` plugin that brought a run
task in and the `runDirectory` property of the Gradle block `surfMinestomServerApi { }`. There is
no replacement task.

Start a server the way the manifest requires:

```
./gradlew shadowJar
java -jar build/libs/NAME-all.jar
```

Replace `NAME` with the base name of your server's shadow jar.

`java -jar` on the shaded jar is required. A Minestom server's agents are declared in the jar
manifest, and a manifest agent only applies when the JVM starts on that jar: launching the main
class off a classpath skips the mixin transformer with no error. If you want a task, write one in
your own build; it has to be an `Exec`, not a `JavaExec`, for the same reason.

## 11. Compatibility shims were removed

3.x kept old signatures, hidden overloads and deprecated declarations so that plugins compiled
against an earlier release still linked. A plugin compiled against 3.x does not link against 4.0.0
anyway, so 4.0.0 drops all of them:

- **Hidden declarations.** The inventory framework's `@Deprecated(level = DeprecationLevel.HIDDEN)`
  overloads and `ViewContainerBackHintComponent`, the hidden `CommonComponents.getEM_DASH()` next to
  the `EM_DASH` field, and the hidden non-inline `PacketOperation(block)` in `PacketOperation.kt`. The inline one was named `PacketOperationInline` on the JVM and is simply
  `PacketOperation` now. A hidden declaration was never visible from source, so you will not notice.
- **`@IntroducedAt` parameters.** Parameters added after 3.0 no longer have a synthetic overload
  with the old signature. Source that passes or omits them compiles as before; only bytecode
  compiled against the old overload has to be recompiled. This covers
  `CoroutineScope.runAtFixedRate` and `runWithFixedDelay` (`catchExceptions`, `taskName`),
  `miniMessageArgument` and the `MiniMessageArgument` constructor (`greedy`),
  `SurfApiStandaloneBootstrap.bootstrap` (`application`), and
  `SurfApiStandaloneBootstrap.enable` (`registerShutdownHook`). The Paper and Minestom settings
  classes have no public constructor or `copy` at all any more; see section 12.
- **`@JvmOverloads` and `@JvmStatic`.** No declaration generates Java overloads or static
  bridges any more; section 20 lists them under "Java consumers are no longer supported".
- **Deprecated declarations.**

| Removed | Replacement |
|---|---|
| `RandomSelector.pick(RandomGenerator)`, `flow(RandomGenerator)` | `pick()`, `flow()`; pass the generator when you create the selector |
| `User.getMeta<T>(key)`, `User.getMeta<T>(key, default)` | `getMetaValue(key)` for the raw string; for other types a parsing transform such as `getMeta(key) { it.toIntOrNull() }` or `getMeta(key, default) { it.toIntOrNull() }` |
| `RedisApi.create(pluginDataPath, pluginsPath, serializerModule)` | `RedisApi.create(serializerModule)` |
| `SurfPaperNmsNbtBridge.getNbtString(itemStack, key)` | No direct replacement; Paper exposes no custom data component. Read item data through `itemStack.persistentDataContainer` and write it with `itemStack.editPersistentDataContainer { }`. PDC values live under `PublicBukkitValues`, so raw keys at the custom data root that other code wrote are not readable this way |
| `forEachPlayerInRegion(action, concurrent)` | `forEachPlayerInRegion(plugin, concurrent, action)`: the plugin comes first and the lambda last, so `forEachPlayerInRegion(plugin) { player -> … }` and `forEachPlayerInRegion(plugin, concurrent = true) { player -> … }` compile. The ABI dump of `surf-api-paper-api` loses `forEachPlayerInRegion (Lorg/bukkit/plugin/Plugin;Lkotlin/jvm/functions/Function2;ZLkotlin/coroutines/Continuation;)` with its `$default` synthetic; the `(Plugin, Z, Function2, Continuation)` versions replace them. |
| `SurfVisualizer.viewers` (`Set<Player>`) | `viewerUuids`; resolve online players with `Bukkit.getPlayer(uuid)` |
| `BlockStateFactory`, its `Builder` and `BlockStateFactoryImpl` in `dev.slne.surf.api.common.util.blockstate` | packetevents' `WrappedBlockState` directly: `stateType.createBlockState()` and its setters (`setAge`, `setFacing`, ...) |

- **Relocation POMs.** `publishRelocationFrom` is gone from the build; see section 4.

## 12. The platform-neutral half of the inventory framework moved packages

Paper and Minestom each carried a full copy of the inventory framework, 61 files per platform.
21 of those files name no platform type, so they live once in `surf-api-inventory-api` under a
package of their own:

| Old package | New package |
|---|---|
| `dev.slne.surf.api.paper.inventory.framework.…` | `dev.slne.surf.api.inventory.framework.…` |
| `dev.slne.surf.api.minestom.inventory.framework.…` | `dev.slne.surf.api.inventory.framework.…` |

The subpackage and the type names are unchanged; only the prefix is, and the platform segment is
gone. These are the declarations that moved:

- `framework.dsl`: the `IFContext` / `IFConfinedContext` / `IFOpenContext` / `IFCloseContext` /
  `IFSlotClickContext` extensions (`cancel`, `openForPlayer`, `openForEveryone`), `LayoutBuilder`
  and `ViewConfigBuilder.layout`
- `framework.view`: `InventoryFrameworkDSL`
- `framework.view.container.component`: `ViewContainerComponent`
- `framework.view.container.component.components`: `ViewBlockCellComponent`
- `framework.view.icon`: `ViewIconColor`, `ViewIconType`
- `framework.view.pagination`: `PaginationPageIndicator`
- `framework.view.settings`: `ViewRows`, `ViewFontMetrics`, `ViewHeaderGeometry`,
  `PaginationViewRows`, `PaginationEmptyRows`, `PaginationButtonPosition`
- `framework.view.settings.align`: `TextAlignment`, `TextAlignmentOptions`
- `framework.view.util`: `GlyphShift`, `shift`

Some of these declarations also changed on the way:

| Removed | Replacement |
|---|---|
| `TextAlignmentOptions(leftShift, padding, containerWidth, charSize, charSpacing, charWidths)` with its `charSize`, `charSpacing` and `charWidths` properties | `TextAlignmentOptions(leftShift, padding, containerWidth)`; the font data lives in `ViewFontMetrics` |
| `TextAlignment.calculateTextWidth(text, options)` | `ViewFontMetrics.measure(component, bold)`, which measures what the header components render, `charSpacing`, `uppercase`, `spaceAsShift` and bold included |
| `ViewHeaderGeometry.titleOptions(charWidths, charSize, charSpacing)`, `columnSpanOptions(columns, charWidths, charSize, charSpacing)` | `titleOptions()`, `columnSpanOptions(columns)` |
| `PaginationPageIndicator.Default` | `PaginationPageIndicator.DEFAULT` |
| `DefaultFontWidths.charWidth`, `textWidth`, `componentWidth` (`@InternalSurfApi`) | `ViewFontMetrics.VANILLA.advance(codePoint, bold)` and `.measure(component, bold)` |
| `DefaultFontWidths.advances` (`@InternalSurfApi`), `ViewFontMetrics.VANILLA.charWidths` as the vanilla width table | `ViewFontMetrics.VANILLA.advance(codePoint)`; `VANILLA` sets `hasVanillaWidths` and an empty `charWidths`, so `VANILLA.copy(charWidths = mapOf(...))` adds overrides on top of the vanilla widths |

`ViewRows.byRows(rows)` throws an `IllegalArgumentException` instead of an `IllegalStateException`
when `rows` is not in 1..6, like `PaginationEmptyRows.byRows`. The `shift(amount)` function is no
longer `inline`; calls compile unchanged. `LayoutBuilder.rows`, which was `@PublishedApi internal`
for the inline `layout { }`, is private; add rows through `row`, `fill`, `empty`, `border` or
`+"..."`.

**There are no deprecated typealiases in the old packages.** An import of one of the names above
from `dev.slne.surf.api.paper.inventory` or `dev.slne.surf.api.minestom.inventory` fails to
resolve; change the import. `surf-api-paper` and `surf-api-minestom` still export every one of these
types, so you edit `import` lines, never your build file.

Everything else stayed where it was, per platform. The views themselves (`AbstractSurfView`,
`AbstractPaginatedSurfView`, the DSL builders and contexts), the buttons, `ViewIcon`,
`ViewFrameAccessor`, the state helpers and the container and its DSL name a platform type. The three
settings types (`SurfViewSettings`, `SimpleViewSettings`, `PaginatedViewSettings`) with their
defaults and builders name none, but they stay with the views they configure. All of these keep
their `…paper.inventory…` and `…minestom.inventory…` packages, so an import of `AbstractSurfView`
or `surfView` does not change.

### Registering and opening views

`View.register()` follows the same rules on Paper and Minestom:

- **One registered instance per class.** The framework finds a view to open by its class, so a
  second instance of the same class used to open an arbitrary one. `register()` now throws an
  `IllegalStateException` when an instance of the class is registered already. Vary a view's content
  through `open(player, data)`, not through several instances. `surfView { }` and
  `paginatedSurfView { }` create one class per call site, so a factory function that builds the
  same view for several arguments has to register one view and pass the argument as data.
- **Register in `SurfLifecycle.onLoad`.** The fork's frame initialises its views once, when surf-api
  enables, and cannot initialise a view that arrives later. `register()` therefore throws an
  `IllegalStateException` that names `SurfLifecycle.onLoad` once surf-api has enabled, instead of
  registering a view that can never open.
- **`open(players)` and `open(players, data)` were removed.** The framework opened all players in
  one shared context, in which every surf view failed on `open`. Call `open(player)` or
  `open(player, data)` once per player, so each player gets a context of their own.

| Removed | Replacement |
|---|---|
| `View.open(players: Collection<Player>)` | `for (player in players) view.open(player)` |
| `View.open(players: Collection<Player>, data: Any)` | `for (player in players) view.open(player, data)` |

### The view DSL on Paper and Minestom

Both platforms have the same view DSL, and the changes below apply to both. The two copies differ
only in their packages (`dev.slne.surf.api.paper.inventory.framework.…` and
`dev.slne.surf.api.minestom.inventory.framework.…`) and in the platform types they name.

- **`header`, `rowText` and `rowTextAt` need no view ref.** `ViewContainerModificationContext`
  carries the view's settings, so these functions take only that context. In a DSL block they
  compile unchanged. An `AbstractSurfView` subclass can call them in `containerDefaults()`, which
  it could not before: it never had an `AbstractSurfViewRef`.
- **A hook or `settings { }` is declared once.** A second `onInit`, `onOpen`, `onFirstRender`,
  `onClick`, `onClose`, `onUpdate`, `containerDefaults` or `settings { }` in one `surfView { }` or
  `paginatedSurfView { }` throws an `IllegalStateException`. The last declaration used to replace
  the earlier ones without a message, so merge two blocks into one.
- **`button(handle)` owns the slot's handlers.** An `onItemClick`, `onClick` or `onRender` on the
  same slot replaces the button's, and `button` replaces an earlier one; the last call wins. Put a
  button on a slot of its own.
- **Subclassing both bases is supported.** `AbstractSurfView` and `AbstractPaginatedSurfView` are
  meant to be subclassed as well as built through `surfView { }` and `paginatedSurfView { }`.
- **On Paper, the page-switch sound plays in the UI category.**
  `SurfViewSettingsDefaults.DEFAULT_PAGINATION_SWITCH_SOUND` used `Sound.Source.PLAYER` there and
  uses `Sound.Source.UI` now, as on Minestom, so a player's UI volume setting controls it
  instead of the Players one. Set `paginationSwitchSound(...)` with a `Sound` of source
  `Sound.Source.PLAYER` to keep the old category.

| Removed | Replacement |
|---|---|
| `header`, `rowText`, `rowTextAt` with an `AbstractSurfViewRef` context parameter | The same functions with the `ViewContainerModificationContext` alone |
| The public constructors of `SimpleViewSettings` and `PaginatedViewSettings` (14 and 18 parameters), `copy`, `componentN`, `equals`, `hashCode`, `toString` | `settings { }`, `simpleViewSettings { }` and `paginatedViewSettings { }`; the classes are no longer data classes, so compare the values you need |
| `ViewContainerModificationContext.equals`, `hashCode`, `toString`, `getContainer` | The container DSL (`addChild`, `removeChild`, `hasComponentOfType`, `removeChildrenOfType`) |
| `ViewContainer`, `StateRegistry` and `DeferredState` with its nested classes; `StateHandle.getRegistry`, `getIndex` and `resolve` | None; they were never meant to be called. Read and write state through the `handle[context]` operators |
| `AbstractSurfViewRef.getRegisteredView()`, `PaginatedSurfViewContext.getRegisteredLayoutTarget()` and `getRegisteredPaginationStateBuilder()`; the getters and setters of the context's hooks, `settings`, `layoutTarget` and `stateRegistry` | None; use `view` inside a callback |
| `SurfViewRef`'s `view`, which returned `SurfViewDSLImpl` | It returns `AbstractSurfView` |
| Direct use of `SurfViewDSLImpl` and `PaginatedSurfViewDSLImpl` | `surfView { }`, `paginatedSurfView { }` or a subclass of `AbstractSurfView`; both classes are `@PublishedSurfApi` now |
| `SurfViewSettingsDefaults.DEFAULT_NAVIGATE_BACK_ON_CLOSE` | `DEFAULT_NAVIGATE_BACK_ON_OUTSIDE_CLICK` |
| `ViewFrameAccessorImpl` of `surf-api-paper-impl`, which was public | Inject `ViewFrameAccessor`; the class is internal now, as on Minestom |

## 13. surf-nats, surf-redis, surf-database-r2dbc and surf-microservice moved into this repository

The four libraries live under `infra/`, with their history, and release with surf-api: one
group, one version, one BOM. Their Kotlin packages did not change, except
`dev.slne.surf.database.utils`, which became `dev.slne.surf.database.util` (below). What changed
are the names a build file or a server sees, and the defaults of surf-database-r2dbc, which change
how a service behaves against an existing database. Section 14 covers the microservice types that
were removed, which no rename fixes, and the upgrade steps for persisted data.

**Coordinates.** Every artifact moved to the group `dev.slne.surf.api`, and its name gained the
`surf-api-` prefix. None of the old coordinates is aliased.

| Old coordinate | New coordinate |
|---|---|
| `dev.slne.surf.nats:surf-nats-<module>` | `dev.slne.surf.api:surf-api-nats-<module>` |
| `dev.slne.surf.redis:surf-redis-<module>` | `dev.slne.surf.api:surf-api-redis-<module>` |
| `dev.slne.surf.microservice:surf-microservice-<module>` | `dev.slne.surf.api:surf-api-microservice-<module>` |
| `dev.slne.surf:surf-database-r2dbc` | `dev.slne.surf.api:surf-api-database-r2dbc` |
| npm `@slne/surf-nats` | npm `@slne/surf-api-nats` |

**`withSurfRedis()`.** The overload `withSurfRedis(version, relocation)` of the Paper, Velocity,
Minestom and Minestom server plugins is removed; call `withSurfRedis()`. It adds
`dev.slne.surf.api:surf-api-redis-api` at the Gradle plugin's own version as a `compileOnly`
dependency. surf-redis is not shaded into plugins and not relocated, also not when it comes in as a
project dependency: surf-api ships the Redis integration. A standalone project gets
`dev.slne.surf.api:surf-api-redis-spring` in `api` instead, because no surf-api jar carries the
integration there; see the standalone paragraph below.

**`withSurfDatabaseR2dbc` is removed.** The `withSurfDatabaseR2dbc(version, relocation)` call of the
Paper, Velocity, Minestom and Minestom server plugins is gone, and so is the relocation of
`dev.slne.surf.database` that it set up, including the one applied for a project dependency. The
database library serves microservices only. A plugin or server that used it moves the database logic
into a microservice, which gets `surf-api-database-r2dbc` from the
`dev.slne.surf.api.gradle.microservice` plugin (section 14).

**Gradle plugins.** The surf-nats and surf-microservice plugins are part of
`surf-api-gradle-plugin` and carry its version.

| Old plugin id | New plugin id |
|---|---|
| `dev.slne.surf.nats` | `dev.slne.surf.api.gradle.nats` |
| `dev.slne.surf.microservice` | `dev.slne.surf.api.gradle.microservice` |

**The standalone modules are removed.** `surf-api-nats-standalone` (`SurfNatsStandalone`, `NatsInstance`) and
`surf-api-redis-standalone` (`StandaloneRedisInstance`) are gone. NATS runs in a Spring context: the plugin context
of a surf-api plugin, or a Spring Boot context that `SurfApiStandaloneBootstrap.adopt` makes surf-api's root context
with `surf-api-nats-spring` on the class path, as in a microservice. Redis runs in the plugin contexts of Paper,
Velocity and Minestom. A program that started surf-nats itself becomes such a Spring Boot application, usually a
microservice. `RedisInstance` is internal API (`@InternalSurfApi`): only the surf-api runtimes implement it, so a
program can no longer provide its own.

**Redis in a standalone application.** A standalone application that is not a microservice, such as
surf-discord, opts into Redis with one switch in its build script:

```kotlin
surfStandaloneApi {
    withSurfRedis()
}
```

The switch adds `dev.slne.surf.api:surf-api-redis-spring` to `api`. surf-api's root context then
gives the application an injectable `RedisApi`, connected before the application's enable hooks
run, and disconnects it and stops the Redis networking on shutdown. The configuration is
`redis/config.yml` in the application's `StandaloneApplication.dataDirectory`, which the application
has to set: without one the start fails. A project that does not call `withSurfRedis()` carries no
Redis integration. Microservices never contain it: the build of `surf-api-microservice-runtime`
fails if its runtime class path contains `surf-api-redis-spring`. The reasons are under "Why
microservices do not use Redis" below.

**Redis and NATS platform plugins.** The `surf-redis-<platform>` and `surf-nats-<platform>`
plugins are gone: surf-api bundles both integrations on Paper, Velocity and Minestom. This changes
three things on a running server:

- Plugins declare no dependency on them. Remove `surf-redis-paper`, `surf-api-redis-paper` and
  their NATS, Velocity and Minestom counterparts from `depend`, `softdepend`, `paper-plugin.yml`
  dependencies, `velocity-plugin.json` and `minestom-plugin.json`. A plugin that still lists one
  fails to load because the plugin does not exist any more.
- The configuration lives in surf-api's data folder, in `redis/config.yml` and `nats/config.yml`.
  That folder is `plugins/surf-paper-api/` on Paper, `plugins/surf-api-velocity/` on Velocity and
  `surf-api` inside the plugins directory on Minestom (`plugins/surf-api/` unless the
  `surf.minestom.plugins` system property moves it). On the first start surf-api copies the file of
  the old plugin folder (`plugins/surf-redis-paper/`, `plugins/surf-api-redis-paper/` and the Velocity
  and Minestom equivalents, for NATS as well) when the new file does not exist. The old file stays
  in place.
- Delete the old `surf-redis-*` and `surf-nats-*` plugin jars from `plugins/`. A leftover jar loads a
  second copy of the integration next to the bundled one.

A plugin receives Redis and NATS as beans of its own context: a `RedisApi`, `RedissonClient`,
`NatsClient` or generated NATS service proxy is injected like any other bean. For the rules, see the
Redis and NATS sections of [docs/spring-migration.md](docs/spring-migration.md).

**surf-redis without fastutil.** surf-redis follows section 7: its public signatures return JDK
collections (`SyncList.snapshot()` returns `ArrayList`, `SyncMap.snapshot()` a `HashMap`,
`SyncSet.snapshot()` a `HashSet`, and the `ByteBuf` list and map codecs read and write `ArrayList`,
`List<Int>` and `HashMap`). A caller that stored a result in a fastutil-typed variable changes the
type; the wire format is unchanged.

**surf-redis without messaging.** The Pub/Sub event bus and the request/response bus are gone;
surf-nats replaces both. Removed are the packages `dev.slne.surf.redis.event` and
`dev.slne.surf.redis.request` and the `RedisApi` members `eventBus`, `requestResponseBus`,
`publishEvent`, `subscribeToEvents`, `registerEventCodec`, `registerEventType`, `sendRequest` and
`registerRequestHandler`, along with the Reactor helpers `Mono.asDeferred()` and the `Tuple2`
destructuring operators from `dev.slne.surf.redis.util`. The surf-nats README maps each of them to
its replacement under "Migrating from surf-redis and surf-rabbitmq". Apart from the lifecycle change
below, the simple-cache changes and the sync structure listener changes after it, sync structures
keep their API and, except for the `SyncValue` SET event, their wire format.

**The Redis codec helper objects are internal.** `RedisVarInt`, `RedisVarLong` and
`RedisUtf8String` left the API; the `ByteBuf` extensions are the replacement. The wire format is
unchanged.

| Removed | Replacement |
|---------|-------------|
| `RedisVarInt.read(buffer)` and `RedisVarInt.write(buffer, value)` | `buffer.readVarInt()` and `buffer.writeVarInt(value)` |
| `RedisVarLong.read(buffer)` and `RedisVarLong.write(buffer, value)` | `buffer.readVarLong()` and `buffer.writeVarLong(value)` |
| `RedisUtf8String.read(buffer, maxLength)` and `RedisUtf8String.write(buffer, value, maxLength)` | `buffer.readString(maxLength)` and `buffer.writeString(value, maxLength)` |
| `RedisUtf8String.MAX_STRING_LENGTH` | The default `maxLength` of the two string extensions, `32_767`. |
| `RedisVarInt.MAX_VARINT_SIZE`, `getByteSize`, `hasContinuationBit` and `writeSlow`, and `RedisVarLong.MAX_VARLONG_SIZE`, `getByteSize` and `hasContinuationBit` | Nothing. They only served the objects' own encoding. |

`RedisCodec`, `RedisCodecException`, `checkEncoding`, `checkDecoding` and every `ByteBuf` extension
stay public. The ABI dump of `surf-api-redis-api` loses the three classes with their `INSTANCE`
fields, constants and members.

**Unused surf-redis declarations are gone.** `surf-redis-core` no longer has the enum
`SimpleSetRedisCacheLuaScripts` and the function `SimpleVersionedSnapshot.fromTuple`. surf-redis
used neither.

**surf-redis runs scripts, cache writes and TTL refreshes on Redisson's async client.** Three
declarations of `surf-redis-core` change. `LuaScriptExecutor.execute` is a `suspend` function that
returns the reply instead of a `Mono`. `RedisExpirableUtils.refreshContinuously` takes `RExpirable`
objects instead of `RExpirableReactive` ones and returns a `Job` instead of a Reactor `Disposable`.
`AbstractStreamSyncStructure.versionCounter` is gone. A script that Redis still answers with
`NOSCRIPT` after three reloads now fails with `RedisNoScriptException` instead of Reactor's
`IllegalStateException` for exhausted retries.

**Sync structures and caches read at once on a wakeup, otherwise every 15 seconds.** Each reads its
Redis stream in a coroutine loop of its own. A sync structure read every second without a wakeup,
and a cache every 250 ms. Both now read at once when a writer wakes them over the Pub/Sub channel
`surf-redis:sync:wakeup`, and otherwise every 15 seconds. A cache publishes the wakeup from the
script that writes.

- **A lost wakeup delays a change by up to 15 seconds,** where it was about 1 second for a sync
  structure and 250 ms for a cache. A wakeup is not stored: a node misses it while its connection is
  down, and the writer sends none when its write timed out or the publication failed. Until then a
  sync structure shows the old state and a cache serves the old value.
- **A node reads the events of its own writes with the next wakeup or fallback read,** so a commit
  that no answer reported, such as that of a write that timed out, resyncs the node up to 15 seconds
  later.
- **An outage is noticed by fewer structures and caches.** A failed read makes a structure resync
  and a cache clear its near cache, and an idle one now reads only every 15 seconds.
- **The Redis user needs the channel `surf-redis:sync:wakeup`,** also for a `RedisApi` with caches
  only. Without the permission to subscribe, the connect fails.
- **Nodes of an earlier 4.0 build publish no wakeup for a cache write.** A node with this version
  therefore sees their cache writes up to 15 seconds late. Events and wakeups of sync structures are
  unchanged in both directions.

`surf-redis-core` changes with it: the public functions `pollContinuously` and
`fetchLatestStreamId` of `dev.slne.surf.redis.util` are internal, the property
`AbstractStreamSyncStructure.stream` is private, and `RedisInstance.streamPollScheduler` is gone.

**`RedisApi` is a consumer view; the lifecycle moved to `OwnedRedisApi`.** `RedisApi` is a sealed
class without lifecycle members. `OwnedRedisApi` extends it, implements `AutoCloseable` and adds
`freeze`, `connect`, `freezeAndConnect`, `disconnect` and `close`; it is what `RedisApi.create`
returns. The `RedisApi` that a plugin context or a hosted application injects is a separate
`@InternalRedisAPI` subtype, so injecting `OwnedRedisApi` fails with
`NoSuchBeanDefinitionException`, and the injected `RedisApi` has no `freeze`, `connect`,
`freezeAndConnect` or `disconnect`. surf-api freezes, connects and disconnects it; delete any such
call on the injected instance. A program that wants its own lifecycle creates an `OwnedRedisApi`
with `RedisApi.create` and calls `close()` or `disconnect()` itself.

| Removed or changed | Replacement |
|--------------------|-------------|
| `RedisApi.freeze()`, `connect()`, `freezeAndConnect()` and `disconnect()` | Members of `OwnedRedisApi`. The injected `RedisApi` has none; surf-api drives its lifecycle. `connect()` and `freezeAndConnect()` return `OwnedRedisApi`. |
| `RedisApi.create(...)` returning `RedisApi` | The same overloads return `OwnedRedisApi`. |
| `RedisApi.redisOsType` | Nothing. The value was never applied, so the property and its `INFO server` probe are gone. |
| `RedisApi.redisson` and `redissonReactive` returning the shared client | They return guarded views. A call fails with `IllegalStateException` while the instance is not connected, also after `disconnect()`, and `shutdown` throws `UnsupportedOperationException`. A cast to `Redisson` fails. |
| `IllegalArgumentException` from `freeze()` and `connect()` | `IllegalStateException`: freezing twice, connecting before freezing, connecting twice and connecting after a disconnect. |
| `SyncStructure` (`SyncList`, `SyncSet`, `SyncMap`, `SyncValue`), `SimpleRedisCache` and `SimpleSetRedisCache` extending `reactor.core.Disposable` and the internal `Initializable` | Nothing. The owning `RedisApi` initializes and disposes them; a plugin can no longer call `dispose()` on a managed structure or cache. |

The ABI dump of `surf-api-redis-api` shows `RedisApi` as an abstract class with a synthetic
constructor, a new class `OwnedRedisApi`, and the deleted members `connect`, `disconnect`,
`freeze`, `freezeAndConnect` and `getRedisOsType` of `RedisApi`. Its `create` and `create$default`
overloads return `OwnedRedisApi`, and the three interfaces lose the supertypes
`reactor/core/Disposable` and `dev/slne/surf/redis/util/Initializable`.

**The simple caches take a required `negativeTtl`, use namespaces verbatim and have consistent
names.** An absent key was not remembered by default, and each call of `cachedOrLoadNullable`
chose with a `Boolean` whether it was, so two callers of one cache could disagree. The index
lookup of a set cache never remembered a `null` result.

| Removed or changed | Replacement |
|--------------------|-------------|
| `RedisApi.createSimpleCache(namespace, ttl, keyToString)` and its `serializer` overload | `createSimpleRedisCache(namespace, ttl, negativeTtl, keyToString)` and `createSimpleRedisCache(namespace, serializer, ttl, negativeTtl, keyToString)`, named like `createSimpleSetRedisCache`. |
| `createSimpleRedisCache` and `createSimpleSetRedisCache` without a negative TTL | Both take `negativeTtl: Duration?` right after `ttl`, with no default. It is how long a `null` loader result is remembered; `null` remembers none, as the old default did. Pass the value you want on every call site, for example `negativeTtl = ttl / 10`. |
| `SimpleRedisCache.cachedOrLoadNullable(key, cacheNull, loader)` | `cachedOrLoadNullable(key, loader)`. A `null` loader result is stored as a marker for the cache's `negativeTtl`, on every node; a read does not extend it, and `put` and `invalidate` replace it. A caller that passed `cacheNull = true` takes a `negativeTtl` on the factory instead. |
| `SimpleSetRedisCache.findCachedByIndexOrLoadNullable(index, value, loader)`, which never remembered a `null` result | It remembers a `null` result for that index value for `negativeTtl`, on the node that ran the loader. Storing an element with that index value, on any node, ends it on every node. `findCachedOrLoadNullable(condition, loader)` has no key to remember a result under and still calls its loader every time. |
| `SimpleSetRedisCache.add(element)` | `put(element)`, with the same `Boolean` result. `add` read like `MutableSet.add` but replaces an element with the same id, as `SimpleRedisCache.put` does. |
| The namespace of both caches with each `:` written as `_` | The namespace is used verbatim, so `clans:eu` and `clans_eu` are two caches. |
| `RedisSetIndexes` accepting any index name | An index name that contains `:` fails with `IllegalArgumentException` when the registry is created. |

A set cache also kept some absent results in memory, such as an unknown id or an empty index. They
expired after a tenth of `ttl`; they now live for `negativeTtl`, and a cache without one does not
keep them.

**Orphaned keys.** A cache whose namespace contains `:` reads and writes other Redis keys than in
3.x: `clans:eu:{clans:eu}:*` replaces `clans_eu:{clans_eu}:*`. The old keys are no longer read or
refreshed and disappear when their TTL runs out; delete them with the commands under "Required
step" below if you do not want to wait. A namespace without `:` keeps its keys.

The ABI dump of `surf-api-redis-api` loses `createSimpleCache-exY8QGI` and the old
`createSimpleSetRedisCache-1Y68eR8`, each with its `$default`, the three-parameter
`cachedOrLoadNullable` with its `$default`, and `SimpleSetRedisCache.add`.
`createSimpleRedisCache-sI0rep0` and `createSimpleSetRedisCache-Mfieg1o` (each with `$default`),
the two-parameter `cachedOrLoadNullable` and `SimpleSetRedisCache.put` replace them.

**Sync structure listeners return a handle, the change types are generic and an append is one
event.** A listener had no handle and no thread contract, `SyncSetChange` and `SyncValueChange`
carried no element type, and a `SyncList` reported the same append as `Appended` on the node that
made it and as `Added(index)` on every other node.

| Removed or changed | Replacement |
|--------------------|-------------|
| `SyncStructure.addListener(listener)` returning `Unit` | It returns an `AutoCloseable`; closing it unregisters the listener. Every call registers independently, so a function registered twice runs twice. |
| `SyncStructure.removeListener(listener)` | Nothing. Close the handle `addListener` returned. A lambda written again never matched the registered one, so the old call removed nothing. |
| `SyncSetChange` and `SyncValueChange` without a type parameter, with `Any` as `element`, `new` and `old` | `SyncSetChange<out E : Any>` and `SyncValueChange<out E : Any>`. A `SyncSet<T>` delivers `SyncSetChange<T>` and a `SyncValue<T>` delivers `SyncValueChange<T>`, so a listener needs no cast. A declaration that names the type adds the argument, such as `(SyncSetChange<UUID>) -> Unit`. |
| `SyncListChange<E>` and `SyncMapChange<K, V>` | `SyncListChange<out E>` and `SyncMapChange<out K, out V>`. |
| `SyncListChange.Cleared` and `SyncMapChange.Cleared`, classes with a public constructor and identity equality | `data object Cleared`, typed `SyncListChange<Nothing>` and `SyncMapChange<Nothing, Nothing>`, like `SyncSetChange.Cleared`. Write `SyncListChange.Cleared`, not `SyncListChange.Cleared()`; `change == SyncListChange.Cleared` now matches. |
| `SyncListChange.Appended(element)` | `SyncListChange.Added(index, element)`. `add` and `addAndAwait` emitted `Appended` on the node that appended; every other node and `addRemote` emitted `Added`. Every append now emits `Added`, with the index the element took on the node that reports it. |
| `SyncMap.replaceIfEqualsAndAwait(key, expectedValue, newValue)` and `SyncMap.removeIfEqualsAndAwait(key, expectedValue)` | `replaceIfEqualsRemote` and `removeIfEqualsRemote`. They write to Redis first, like the other `*Remote` methods, and keep their result and events. |

The threads that run a listener are now part of the contract, stated on `SyncStructure.addListener`:
a mutation without the `Remote` suffix notifies synchronously on the calling thread, a `*Remote`
mutation on the thread that resumes the calling coroutine, and a change of another node on a
Redisson thread. That thread belongs to the Redisson executor, no longer to a Netty event loop. A
listener must not block and hands the event to the owning thread before it touches state that
belongs to one. `SyncSet.add`, `remove`, `clear` and `removeIf`, and `SyncMap.remove`, `removeIf`
and `clear`, notified after they issued the Redis write; every local mutation of every structure
now notifies before it issues the write.

The ABI dump of `surf-api-redis-api` loses `SyncStructure.removeListener`, the `Unit` form of
`addListener`, `SyncListChange$Appended` with its constructor, `component1`, `copy`, `copy$default`
and `getElement`, the public constructors of `SyncListChange$Cleared` and `SyncMapChange$Cleared`,
and `SyncMap.replaceIfEqualsAndAwait` and `removeIfEqualsAndAwait`. `addListener` returning
`AutoCloseable`, the `INSTANCE`, `equals`, `hashCode` and `toString` of both `Cleared` objects and
`replaceIfEqualsRemote` and `removeIfEqualsRemote` replace them. Erasure keeps the descriptors of
`SyncSetChange`, `SyncValueChange` and the other event classes as they were.

**A resync waits for own writes.** A sync structure applies a resync snapshot only once no own write
of the node is in flight and no event of another node is half applied, and applies no events of
other nodes while it waits. A node that keeps writing to the structure while a resync waits delays
that resync and the events of other nodes, and logs a warning after about five seconds. Own writes
issued back to back, each before Redis acknowledged the previous one, resync the structure. Give a
`SyncMap` value type an `equals` that compares content: without it, a put of a new instance with the
same content resyncs the map.

**Remote reads leave the local view to a resync.** `SyncValue.getRemote()` and `snapshotRemote()` of
`SyncList`, `SyncMap` and `SyncSet` replaced the local view with the snapshot they read when it was
ahead. They now leave the local view unchanged and request a resync when the snapshot is ahead of
it, so `get()` or `snapshot()` right after them may still return the older state; use the returned
value where the committed state matters. The first load of a structure waits for own writes like a
resync, so a node that keeps writing to a structure while its `RedisApi` connects delays the
connect.

**Cancelling a `*Remote` call no longer abandons the write.** The call returns, or throws its
cancellation, only after Redisson received the answer or gave up on it. Its event is applied once
the dispatcher of the caller resumes the call; if the dispatcher rejects the resumption, a resync
replaces the local view. Do not block that dispatcher.

**`SyncList` removals match by encoding.** `SyncList.remove`, `removeAndAwait` and the application
of another node's removal match elements by their encoding instead of `equals`, as Redis does.
`removeIf` and `removeIfAndAwait` still select by the predicate, but Redis removes the first
occurrence of each encoded value, so the list resyncs when it keeps an element in front of a removed
one that has the same encoding.

**A sync structure resyncs on a change that no answer accounts for.** It does so when its poll reads
an event of its own that Redis never reported to it, such as the commit of a write that timed out or
of a script that Redisson sent twice, and when the version counter starts again because Redis lost
the keys. A `SyncValue` set of another node applies only to the value it replaced: a node that holds
another value resyncs instead, and its listeners hear about the change from that resync.

**A resync notifies the listeners.** A resync replaced the local view of a sync structure without
events, so a listener never heard about the changes it brought, such as the write of another node
that arrived together with an own write. It now delivers the difference between the old and the new
view in the change types of a mutation, on a Redisson thread. The first load of a structure still
notifies nobody.

- A listener can now run where it did not run before, also for an own write that Redis rejected:
  the resync reports how the view changes back.
- The events describe the difference, not the mutations. A `SyncList` can report `Updated`,
  `RemovedAt` or an `Added` in front of other elements, and no structure reports `Cleared` from a
  resync.
- A value or element counts as changed when its encoding changed.
- A mutation that another thread makes while a resync delivers its events can notify first. A
  listener that needs the current state reads the structure.

**An unreadable Redis value no longer fails the connect.** One value of a sync structure that could
not be decoded, such as a left-over 3.x value, failed the load of the structure and with it the
connect of its `RedisApi`. The structure now logs the value with its key and leaves it out of the
local view, and a `SyncValue` reads as its default value. `getCached` of a `SimpleRedisCache` and
`getCachedById` of a `SimpleSetRedisCache` return `null` instead of throwing, without refreshing the
TTL of the key. The value stays in Redis, so delete the 3.x keys all the same. A `SyncList` index
now counts the readable elements only; `getRemote`, `setRemote` and `removeAtRemote` take the Redis
index.

**A `SyncValue` SET event carries the replaced value** as a second field. When the key was absent,
a compare-and-set (`compareAndSetRemote`, `updateAndGetRemote` or `getAndUpdateRemote`) carries the
encoded default value there, and the other sets omit the field. A 4.0 node reads a SET event without
that field as a write to an absent key, so 3.x and 4.0 nodes must not share a `SyncValue`. The
deletion of `surf-redis:sync:*` that section 20 requires before the first 4.0 start covers this.

**Plugin `SerializersModule` beans override surf-api's serializers.** The JSON of a `RedisApi`
merges its serializers modules in a fixed precedence; a later module wins a contextual serializer
of the same type:

1. `SurfSerializerModule.all`, the surf-api defaults.
2. The `SerializersModule` beans of the plugin context, in `@Order`: a bean with a higher order
   value overrides one with a lower value.
3. `JavaUUIDStringSerializer` for `UUID`, which no module replaces.

A bean that returns `SurfPaperSerializerModule.all`, or any module that overrides a surf-api
serializer, no longer fails the plugin start with `SerializerAlreadyRegisteredException`. The same
precedence applies to the `serializerModule` argument of `RedisApi.create`. A plugin module cannot
change how a `UUID` is written, because Redis values keep the string form.

**The static factories need surf-api's root context.** `RedisApi.create(...)` and
`NatsClient.create(...)` no longer find their implementations through `ServiceLoader`; they read
beans of surf-api's root context. A call before that context exists, such as in a Paper plugin's
bootstrapper, fails with `IllegalStateException`. surf-redis and surf-nats ship no
`META-INF/services` files for them any more, so a shaded copy needs no service-file merging for
these lookups. Inject `RedisApi` and `NatsClient` instead of creating them where you can.

**`NatsClient.create` works as a bean, not as a free-standing client.** In 4.0 only the Spring
context of a plugin or microservice connects a client, and it connects the clients it created when
it starts. A client that no context connected, such as a `create` result kept in a field or a local
variable, takes no share of the connection. It throws `IllegalStateException` from `publish`,
`registerListener`, `registerService`, `service()` and every call of a service proxy, even while
another plugin uses NATS. The message names the client and points to the NatsClient bean of a
surf-api context. Replace the free-standing client with the bean from the context, or declare the
client you build with `create` as a bean:

```kotlin
@Bean(destroyMethod = "close")
fun natsClient(): NatsClient = NatsClient.create("status-app")
```

The context connects a bean client after it created every singleton, so NATS operations of a bean
client start in the lifecycle hook (`SurfLifecycle.onLoad` or later), not in constructors or
`@PostConstruct`; injecting the client or a service proxy is fine.

**Tests that use surf-api beans.** surf-api's beans, and the API that reads them such as
`ConfigHandles.open`, `RedisApi.create` and `NatsClient.create`, work only while surf-api's root context runs, which a plain JUnit test never starts. Add
`surf-api-standalone-testing` to the test runtime:

```kotlin
testRuntimeOnly("dev.slne.surf.api:surf-api-standalone-testing:VERSION")
```

Replace `VERSION` with the surf-api version. The module registers `SurfApiStandaloneTestSession`, a
JUnit Platform `LauncherSessionListener` that starts surf-api's standalone runtime once per test JVM
and shuts it down after the last test.

`surf-api-standalone-testing` installs no NATS platform. A client from `NatsClient.create` throws
`IllegalStateException` from `publish`, `registerListener`, `registerService` and `service()` in a
test too, and a `surfContextRunner` context that uses NATS fails its refresh. A test that needs a
connected client runs on a real plugin server or in a microservice (Spring Boot) context.

**The persistent interceptor SPI is internal.** These declarations are `@InternalNatsApi` and left
the public API dump:

- `NatsPersistentInterceptor` with `intercept`.
- `NatsPersistentCall` with `serviceName`, `methodName`, `messageId`, `deliveryCount`,
  `requestFingerprint` and `proceed`.
- `NatsPersistentReply` with `format`, `bytes`, `restore` and `error`.
- The `NatsClient.registerService` overload that takes an interceptor, and its extension
  `registerService(implementation, interceptor)`.

Only the reliability module of surf-microservice uses them, and custom interceptors are not
supported. For at-most-once handling, put `@NatsTransactional` on the `@NatsService` bean
(section 14). A handler that has to tolerate a repeated call reads `messageId` from
`natsPersistentContext()`, and the caller pins that id with `withNatsIdempotencyKey`.
`NatsRedeliveryException`, `NatsPersistentContext` and `NatsPersistentLimits` stay public.

**`NatsHandlerLimits.setDefaults` was removed from the public API.** `NatsHandlerLimits` is
`@InternalNatsApi` now, because the defaults are JVM-wide and surf-microservice-database already
sets them to the size of its connection pool. An application that called `setDefaults` sets the
limits in `nats/config.yml` instead:

- `max-concurrent-handlers` and `max-concurrent-long-handlers` for every service, which the
  environment variables `SURF_NATS_MAX_CONCURRENT_HANDLERS` and
  `SURF_NATS_MAX_CONCURRENT_LONG_HANDLERS` override.
- `max-concurrent-handlers-by-service` and `max-concurrent-long-handlers-by-service` for single
  services, keyed by the proto full name of the service.

**Offloaded RPC payloads have a size limit.** A request or result that exceeds the NATS
`max_payload` travels through a JetStream object store bucket. surf-nats now rejects an object
above 32 MiB (33554432 bytes) without loading it, so a caller with write access to the bucket can
no longer exhaust the heap of a service instance. The sender fails with an
`IllegalArgumentException`, the receiver with an error reply that names the limit, and a
persistent call without a result is dead-lettered without redeliveries. Set another limit with
`max-offloaded-payload-bytes` in `nats/config.yml`: a positive number of bytes, or `default` for
the 32 MiB limit. The setting applies per JVM instance; the Kotlin/JS client uses the default.
Calls with payloads below the limit are unchanged.

The buckets `surf-nats-payloads` and `surf-nats-persistent-payloads` are now created with a size
limit of 1 GiB each, and a full bucket rejects new objects until others expire. The NATS server
reserves that storage per bucket and refuses to create a bucket when its `max_file` limit for
JetStream is smaller, so give the server at least 2 GiB of JetStream file storage. A bucket that
already exists keeps its configuration, and surf-nats logs a warning for it at the first large
call. Delete the bucket to apply the limit; its objects are lost, but they expire after 10
minutes or 7 days.

**A persistent service replies only to allowed reply subjects.** A persistent RPC carries its
reply subject in `Surf-Reply-To`, and a service used to publish the result to any subject the
caller named. It now does so only for a subject that starts with one of the prefixes of
`reply-subject-prefixes` in `nats/config.yml`, by default `_INBOX.`. A call with another reply
subject does not run: it is dead-lettered with the `Surf-Error`
`dev.slne.surf.nats.rpc.delivery.ReplySubjectNotAllowedException`, its caller gets no reply, and
the service logs the subject. Callers that use surf-nats clients or a NATS client with its default
inbox are unaffected, because their reply subjects start with `_INBOX.`. An external caller that
replies to another subject, or to an inbox with a custom prefix, adds that prefix:

```yaml
reply-subject-prefixes:
  - "_INBOX."
  - "billing.replies."
```

**The generator maps unsigned protobuf integers to `UInt` and `ULong`.** In 3.x a `uint32` field
was an `Int` and a `uint64` field a `Long`, so a value from 2^31 or 2^63 upwards read as negative
in Kotlin and not in TypeScript. The generated properties, constructor parameters, list elements
and map keys and values change as follows:

| Proto type | 3.x Kotlin | 4.0 Kotlin |
|------------|------------|------------|
| `uint32`   | `Int`      | `UInt`     |
| `fixed32`  | `Int`      | `UInt`     |
| `uint64`   | `Long`     | `ULong`    |
| `fixed64`  | `Long`     | `ULong`    |

`int32`, `sint64`, `int64`, `sfixed32` and `sfixed64` are signed in protobuf and keep `Int` and
`Long`. A `[default]` becomes an unsigned literal, for example `4_294_967_295u` instead of `-1`.
The wire encoding is unchanged, so 3.x and 4.0 services and TypeScript callers keep talking to each
other during the rollout. Kotlin code that reads or builds these fields converts at the boundary,
for example `request.id.toLong()` or `1L.toULong()`.

**An `ALL_INSTANCES` call with an `Answer` throws when instances are still missing at the
timeout.** `Answer.Unknown` used to cover two cases: every instance answered unknown, and the
timeout passed with replies missing. It now means only the first. A call whose timeout passes
before every running instance has answered throws `NatsCallTimeoutException`, as an `ANY_INSTANCE`
call does, and the TS client rejects with `NatsCallTimeoutError`. A failure of one instance still
wins over the timeout and is thrown instead. A call with no instance serving the method still
returns `Unknown` at once. The call tracks the running instances through the presence messages,
so a silent live instance keeps it from ending early, and an instance that left or stopped
announcing for 15 seconds no longer counts.

The presence tracking has a warm-up of one second after the first `service()` call of a client
and after a reconnect. A call in that window that gets no `Known` answer cannot end early and
waits for its timeout. It then returns `Unknown` only if the warm-up has ended, at least one
instance is known and every known instance has answered. Otherwise it throws. So a call without a
known answer throws when its timeout is shorter than the warm-up, and when the last running
instance stopped while it waited. Code that read `Unknown` as "offline" or "not found" handles the
exception:

```kotlin
val answer = try {
    players.findServer(FindServerRequest(playerId = "alice"))
} catch (_: NatsCallTimeoutException) {
    null // an instance did not answer in time: the player may still be online
}
```

The TS client used to wait for the full timeout and resolve `{ known: false }`. It now tracks the
instances itself: on the first `callAnswer` of a service it subscribes to `surf.presence.<service>`
and publishes a `query` there, which needs the permission for both, and it ends early once every
running instance has answered. Its first call to a service falls into the warm-up.

**Database exceptions are classified by one family of predicates.** The package
`dev.slne.surf.database.utils` is now `dev.slne.surf.database.util`, and its two classifier
families merged into one set of extension functions on `Throwable`. Every predicate walks the whole
cause chain, so it answers the same for the `ExposedR2dbcException` of a statement, for the driver
exception under it and for a wrapper such as `AtomicOperationInProgressException`. Rewrite the
imports of the predicates. Those that had an `ExposedR2dbcException` receiver now take any
`Throwable`, and no longer look at the direct cause only.

The `asX` accessors, `unwrap` and `causeAs` are removed. They rethrew the exception on a mismatch,
so `isX` plus the rethrow replaces them:

| Removed | Replacement |
|---|---|
| `e.asDataIntegrityViolation()` | `if (!e.isDataIntegrityViolation()) throw e` |
| `e.asBadGrammar()` | `if (!e.isBadGrammar()) throw e` |
| `e.asPermissionDenied()` | `if (!e.isPermissionDenied()) throw e` |
| `e.asRollbackException()` | `if (!e.isRollbackException()) throw e` |
| `e.asTimeoutException()` | `if (!e.isTimeoutException()) throw e` |
| `e.asTransientResourceException()` | `if (!e.isTransientResourceException()) throw e` |
| `e.asNonTransientResourceException()` | `if (!e.isNonTransientResourceException()) throw e` |
| `e.unwrap()`, `e.unwrap<E>()` and `e.causeAs<E>()` | Check with the matching `isX`. To read the driver exception, search the cause chain: `generateSequence<Throwable>(e) { it.cause }.filterIsInstance<E>().firstOrNull()`. |

A catch block that used `asDataIntegrityViolation()` to find out that a row "already exists" also
swallowed foreign key, `NOT NULL` and check violations. Use `isDuplicateKeyViolation()`, which
matches unique and primary key violations only (SQLSTATE `23505` on PostgreSQL, error code `1062` on
MariaDB):

```kotlin
// before
catch (e: ExposedR2dbcException) {
    e.asDataIntegrityViolation()
    return false
}

// after
catch (e: ExposedR2dbcException) {
    if (!e.isDuplicateKeyViolation()) throw e

    return false
}
```

The ABI dump of `surf-api-database-r2dbc` loses the classes
`dev/slne/surf/database/utils/DuplicateKeyKt` and
`dev/slne/surf/database/utils/ExposedR2dbcExceptionUtilsKt`, and gains
`dev/slne/surf/database/util/DatabaseExceptionsKt`. The README of the library lists the predicates.

**The current-timestamp defaults and the auditable tables changed.** `CurrentOffsetDateTime` and
`CurrentZonedDateTime` are objects without a flag. The `includeUpdate` flag had no effect on
PostgreSQL, and `CurrentZonedDateTime` had no `WithUpdate` counterpart. The update flag is now
internal to `AuditableTable` and `AuditableULongIdTable`, and no other column can ask for
`ON UPDATE`. `AuditableLongIdTable` is renamed `AuditableULongIdTable`, after the `ULongIdTable`
it extends:

| Removed | Replacement |
|---|---|
| `CurrentOffsetDateTime.WithoutUpdate`, `CurrentOffsetDateTime()` and `CurrentOffsetDateTime(false)` | `CurrentOffsetDateTime` |
| `CurrentOffsetDateTime.WithUpdate` and `CurrentOffsetDateTime(true)` | None. Extend `AuditableTable` or `AuditableULongIdTable` for a column that follows updates. |
| `CurrentZonedDateTime()`, `CurrentZonedDateTime(false)` and `CurrentZonedDateTime(true)` | `CurrentZonedDateTime` |
| `CurrentTimestampBase(columnType: IColumnType<T & Any>, includeUpdate: Boolean)` | `CurrentTimestampBase(columnType: UtcInstantDateTimeColumnType<T>)`, with `T : Any`. |
| `AuditableLongIdTable` | `AuditableULongIdTable` |

The emitted DDL does not change, so no table needs a migration. `updated_at` stays current only when
`createStatement()` of the table produces the DDL, which `SchemaUtils` runs: MariaDB gets an
`ON UPDATE CURRENT_TIMESTAMP` clause on the column and PostgreSQL gets the trigger. A table that a
hand-written migration creates needs the clause or the trigger itself.

The ABI dump of `surf-api-database-r2dbc` loses the classes
`dev/slne/surf/database/columns/time/CurrentOffsetDateTime$Companion` and
`dev/slne/surf/database/table/AuditableLongIdTable`, the constructors `CurrentOffsetDateTime(Z)`,
`CurrentZonedDateTime(Z)` and `CurrentTimestampBase(IColumnType, Z)` with their default-argument
variants, the `Companion` field and the no-argument constructor of `CurrentOffsetDateTime`, and
the no-argument constructor of `CurrentZonedDateTime`. It gains the class
`dev/slne/surf/database/table/AuditableULongIdTable`, the `INSTANCE` fields of the two objects and
the constructor `CurrentTimestampBase(UtcInstantDateTimeColumnType)`.

**`pool.sizing.initial-size` of surf-database-r2dbc defaults to `default`, which means `1`.** It was
`10`. In code, `PoolConfig.Sizing.initialSize` is an `IntOr.Default` instead of an `Int`: write
`IntOr.Default(5)` for `5`, and read the number from `resolvedInitialSize`. The value is the minimum
that the pool restores when a transaction finds no idle connection, and the missing connections open
one after the other, so with `10` up to ten concurrent transactions waited for ten connects in a
row. An existing `database.yml` keeps its value: set `initial-size: default` there. The pool also
skips an idle connection that the driver reports as closed, for example after a database restart,
and takes the next one.

### Why microservices do not use Redis

A microservice carries no Redis integration, for three reasons:

- A microservice communicates only through NATS. Redis would add a second channel next to it.
- The clients cache. A plugin keeps the data it needs in its own cache, which answers faster than a
  call to the microservice and saves a round trip. A shared Redis cache in front of the
  microservice would add a hop instead.
- A microservice is not bound to the clients' Redis protocol. Plugins share Redis structures
  between servers in a shared format; a microservice that used them would have to follow every
  change to that format. It keeps its state in its database and answers through NATS instead.

A standalone application that is not a microservice, such as surf-discord, can still use Redis: it
opts in with `withSurfRedis()` in `surfStandaloneApi { }`, as described under "Redis in a standalone
application" above. Code that started `StandaloneRedisInstance` in 3.x moves there.

## 14. Microservices became Spring Boot applications

A surf microservice is a Spring Boot application. The `Microservice` base class, its launcher and
its integration SPI are gone, together with `DatabaseApi`. Section 13 renames the coordinates. The
types below were removed, so code that used them does not compile. The runtime and the other
modules are documented in the surf-microservice README.

**Entry point.** Replace the `Microservice` subclass with a `@SpringBootApplication` class and a
`main` function. The function needs a block body, because `runMicroservice` returns `Nothing`:

```kotlin
@SpringBootApplication
class PunishApplication

fun main(args: Array<String>) {
    runMicroservice<PunishApplication>(args)
}
```

The Gradle plugin finds the `main` function itself. Remove `@AutoService(Microservice::class)` and
the KSP processor `surf-microservice-processor`, which listed the main class and the migrations.

**Removed types and their replacements.**

| Removed | Replacement |
|---|---|
| `Microservice` | A `@SpringBootApplication` class and `runMicroservice<App>(args)` |
| `Microservice.name`, `Microservice.dataPath` overrides | The `MicroserviceInfo` bean. Keep the 3.x name, as "The microservice name" below explains. The name comes from `SURF_MICROSERVICE_NAME`, then `spring.application.name`, then the class name without an `Application` or `Microservice` suffix. The directory comes from `SURF_MICROSERVICE_CONFIG_DIR`, default `config`, and is also the property `surf.config-directory`. |
| `onBootstrap(args)` | `onLoad` or `onEnable` of a `SurfLifecycle` bean. Open resources in the constructors and `@Bean` methods of the beans that own them. The arguments are Spring Boot's `ApplicationArguments`. |
| `onDisable()` | `onDisable` of a `SurfLifecycle` bean, or `@PreDestroy` and `destroyMethod` of the bean that owns the resource |
| `DatabaseApi`, `DatabaseApi.create`, `TestOnlyDatabaseApi`, `Microservice.database` | The injected `R2dbcDatabase` and `SurfMigrationRunner` beans. The Spring context opens and closes the pool. |
| `migrate(DatabaseApi, …)`, `migrateReliabilitySchema` | `SurfMigrationRunner.migrate(…)` and the `ReliabilityMigrationSet` bean |
| `generateMigrationScript(DatabaseApi, …)` | `R2dbcDatabase.generateMigrationScript(…)` |
| `AtomicOperations(DatabaseApi, …)` | The injected `AtomicOperations` bean, or `AtomicOperations(R2dbcDatabase, …)` |
| `DatabaseCustomizer.configureDatabase` | A `SurfDatabaseConfigurer` bean |
| `DatabaseCustomizer.configureMigrations` | A `MigrationSet` bean |
| `DatabaseCustomizer.runMigrations = false` | The property `surf.database.migrations.enabled=false`, only for a service that ships migrations and does not want them to run |
| `ListedMigrations` and the KSP processor | Convention. SQL in `db/migration` (or `db/migration/<vendor>`) and every `SurfMigration` below the package of the `@SpringBootApplication` class run in the set of the service. |
| `registerTransactionalService<T>(impl)` | `@NatsTransactional` on the `@NatsService` bean |
| `Microservice.events` | The injected `TransactionalEvents` bean |
| `TransactionalHandlerFixture.create(databaseApi)` | `TransactionalHandlerFixture.create(database, migrationRunner)` |
| `ReliabilityCustomizer` | A `ReliabilityConfig` bean |
| `MicroserviceIntegration`, `MicroserviceIntegrationContext` and the order constants | Ordinary beans. A resource that must start or stop at a fixed point is a `SmartLifecycle` bean with a phase: below `0` before the surf-api hooks, above `0` after them. |
| `MicroserviceHealthContributor`, `MicroserviceHealthCheckResult`, `MicroserviceHealthStatus` | A Spring Boot `HealthIndicator` bean. The bean name without the `HealthIndicator` suffix is the component name. |
| `Microservice.commands`, command registration in `onBootstrap` | `MicroserviceCommand` beans of the command DSL, or the `MicroserviceCommandRegistry` until the application is enabled, see "Commands of a microservice use the command DSL" below |
| `surf-nats-standalone` and `SurfNatsStandalone` in a microservice | The NATS beans of the Spring context. Remove your own start and shutdown calls. |
| `MigrationSpec.classPackage(...)` | `classes(...)` or `classNames(...)`. A microservice needs neither: it runs every `SurfMigration` below the package of its `@SpringBootApplication` class. |
| `MicroserviceCommandResult`, with `Success` and `Failure`, of `surf-api-microservice-api` | Nothing, the type is removed. A command fails with `fail { error(message) }` or an exception. |
| The `@Bean` methods `reliabilityConfig`, `reliabilityMigrationSet`, `atomicOperations` and `transactionalEvents` of `MicroserviceReliabilityAutoConfiguration`, and `surfDatabaseConfig` of `SurfDatabaseAutoConfiguration` | Nothing to call. The methods are internal and the auto-configuration classes stay public. The beans keep their names and types: inject them. A bean of your own type replaces `ReliabilityConfig`, `AtomicOperations` and `TransactionalEvents`, which back off; `reliabilityMigrationSet` always applies. |

**Behavior that changed.**

- The context creates the NATS client and connects it. Delete your own `NatsClient.create(...)`.
- The database opens and migrates while the context starts, before the surf-api hooks, so a
  schema fix in `onEnable` comes too late for beans that already injected `R2dbcDatabase`.
- A `@NatsService`, `@NatsTransactional` or `@NatsListener` bean is always created eagerly, even
  with `spring.main.lazy-initialization=true`. A bean of these kinds that is first created after
  the application was enabled fails.
- A `@NatsTransactional` bean needs the reliability module of surf-microservice; without it the
  start fails. `NatsServiceInterceptorProvider` and `Class.isNatsTransactional()` are internal
  (`@InternalNatsApi`): custom interceptor providers are not supported.
- A `DatabaseConfig` bean of the application is validated and used as it is, without the
  `SURF_DATABASE_*` overrides. `SURF_CONFIG_DIRECTORY` has no effect in a microservice: use
  `SURF_MICROSERVICE_CONFIG_DIR`.
- `ConnectionDetails` `username` and `password` default to a blank string instead of `root` and
  `1234`. A `database.yml` that does not exist yet is written without credentials, and a blank
  `username` fails the start. Set `SURF_DATABASE_USERNAME` and `SURF_DATABASE_PASSWORD`, or
  `credentials.username` and `credentials.password` in the file. An existing `database.yml` keeps
  the credentials written into it, `root` and `1234` included: replace them. A `DatabaseConfig`
  bean of the application is checked the same way. A blank `password` is accepted.
- Exposed's implicit retries are off. `SurfDatabaseAutoConfiguration` sets `defaultMaxAttempts` to
  `1`, where Exposed's default is `3`, so a transaction runs its block once. Retry a transient
  conflict with `R2dbcDatabase.retryingTransaction`, or restore Exposed's retries for every
  transaction with a `SurfDatabaseConfigurer` bean that sets `defaultMaxAttempts = 3`.
- `R2dbcDatabase.retryingTransaction` takes `isolation: IsolationLevel? = null`. Without an
  `isolation` argument it runs at the database's default level, `defaultR2dbcIsolationLevel`, which
  is `READ COMMITTED` unless a `SurfDatabaseConfigurer` sets another. The default is no longer a
  fixed `READ COMMITTED`.
- A `SurfDatabaseConfigurer` that replaces `typeMapping` keeps the UTC mapping of Exposed's
  `timestamp()` and `datetime()` columns: surf-api registers it on the replacement. A replacement
  that is not an `R2dbcRegistryTypeMapping` fails the start.
- `AtomicOperations` and `ReliabilityConfig` beans of the application replace the defaults of the
  reliability module.
- `MicroserviceInfo` rejects an invalid name when it is constructed, with an
  `IllegalArgumentException`: lowercase letters and digits in groups separated by single hyphens,
  at most 40 characters. A service whose name came out invalid failed the start before as well.
- The runtime auto-configuration starts only under `runMicroservice`. A `MicroserviceInfo` bean
  on its own, as a test context registers it, activates the database and reliability modules and
  nothing else.
- The health indicator of `MicroserviceDatabaseAutoConfiguration` is the bean
  `databaseHealthIndicator`, no longer `database`. Its health component is still `database`.
- A command of the service with a label of a built-in replaces that built-in. Two commands of the
  service with one label fail the start.
- A bean that closes the context with `SpringApplication.exit` sets the exit code of the process.
  The `exit` command exits with `0`, a failed start with `1`.

### Commands of a microservice use the command DSL

`MicroserviceCommand` was a class with an `execute` that received a `List<String>`; it is now an
alias of the command DSL's `SurfCommand`, as `PaperCommand`, `VelocityCommand` and `MinestomCommand`
are. `MicroserviceCommands` and `microserviceCommand { }` are removed, without a bridge. Argument
types and commands for any sender run in a microservice unchanged.

```kotlin
// before
@Component
class BansCommand(private val bans: BanRepository) : MicroserviceCommand("bans", "b") {
    override val description = "Counts the active bans: bans <player uuid>"

    override suspend fun MicroserviceCommandContext.execute(args: List<String>) {
        val player = args.firstOrNull()?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: fail("Usage: bans <player uuid>")
        sendLine("Active bans of $player: ${bans.count(player)}")
    }
}

// after
@Component
class BansCommand(private val bans: BanRepository) : MicroserviceCommand("bans", "b") {
    override fun MicroserviceCommandScope.define() {
        description("Counts the active bans of a player.")

        val player = argument("player", uuid())

        executes { sendReply { info("Active bans of ${player()}: ${bans.count(player())}") } }
    }
}
```

| Before | After |
|---|---|
| `MicroserviceCommands.register(command)` | The injected `MicroserviceCommandRegistry`, until the application is enabled |
| `microserviceCommand("echo") { args -> … }` | `registry.register(command("echo") { val text = argument("text", greedyString()); executes { … } })` |
| `MicroserviceCommands.all`, `find` | No replacement; `help` lists the commands |
| `description` property | `description(…)` in `define` |
| `name`, `aliases` | `name`, `aliases`; `aliases` is a `List<String>` |
| `matches(label)` | No replacement |
| `args` and their checks | Typed arguments, read with `target()` |
| `sendLine(message)` | `sendReply(component)` or `sendReply { … }` |
| `sendError(message)` without failing | No replacement; an error line comes from a failed command |
| `fail(message)`, `MicroserviceCommandException` | `fail { error(message) }`, which throws Brigadier's `CommandSyntaxException` |
| `source` | `sender.source` |
| `requestShutdown()` | `sender.requestShutdown()` |
| The context as a `CoroutineScope` | `coroutineScope { }` inside `executes { }` |

The ABI dump of `surf-api-microservice-api` loses the class `MicroserviceCommand` (its constructor,
`execute`, `getAliases`, `getDescription`, `getName`, `matches`), the class
`MicroserviceCommandContext` (`fail`, `getCoroutineContext`, `getSource`, `requestShutdown`,
`sendError`, `sendLine`), the class `MicroserviceCommandException` (its constructor and
`getMessage`), `MicroserviceCommandFunctionKt.microserviceCommand` with its `$default`, and the
object `MicroserviceCommands` (`INSTANCE`, `find`, `getAll`, both `register` with
`register$default`). It gains `MicroserviceCommandSender` and `MicroserviceCommandKt` with `command`
and `node`.

What behaves differently:

- Brigadier parses a console line. Only `string()` arguments take quotes, a greedy argument receives
  quotes and backslashes as typed, and a backslash outside quotes escapes nothing.
- `microservicectl` still hands over its arguments unchanged, each as one argument of the command. A
  greedy argument takes all remaining ones, joined by spaces.
- The console reads a `!` as typed; it no longer expands `!!` or `!word` from the history.
- `help` also takes a command and shows its usage.
- A command that throws anything but a command failure answers "An unexpected error occurred while
  running that command"; the log holds the exception. An `Error` is reported like an exception.
- A command of the service replaces a built-in with one of its labels, also from a bean. Two
  commands of the service with one label fail the start.
- `Tab` on the console completes arguments as well as labels.
- Failures show colours on a terminal. Without one, the console and `microservicectl` write plain
  text.
- The console and `microservicectl` show the built-in failures of the DSL in English. A service adds
  translations of its own keys to Adventure's `GlobalTranslator`.

A standalone service that does not use the microservice runtime gets no commands: it has no console
or command socket for them.

**Database defaults and persisted data.** surf-database-r2dbc 4.0 sets four defaults that change
how a service behaves against an existing database. The README of the library has the SQL and the
table of affected column types: [Upgrading data from surf-database-r2dbc before
2.4.0](infra/database-r2dbc/README.md#upgrading-data-from-surf-database-r2dbc-before-240).

- **UTC session time zone.** Every R2DBC and Flyway connection runs with the session time zone
  `UTC`, whatever the JVM zone and the server zone are. Exposed's `timestamp()` and `datetime()`
  columns and `CURRENT_TIMESTAMP` defaults are read and written as UTC. Rows that an older version
  wrote are not converted: its PostgreSQL sessions used the JVM zone, its MariaDB sessions the
  server zone. If both were UTC, no row changes. Otherwise the README names the fix per column type.
- **`READ COMMITTED` isolation.** Transactions default to `READ COMMITTED`, no longer to
  `READ UNCOMMITTED`. On MariaDB a transaction no longer sees rows that others wrote and did not
  commit; PostgreSQL never allowed that. No stored data changes. To keep the old level, add a
  `SurfDatabaseConfigurer` bean that sets
  `defaultR2dbcIsolationLevel = IsolationLevel.READ_UNCOMMITTED`.
- **Lock timeout of 10 s.** A pooled connection waits at most `pool.timeouts.lock-timeout-millis`
  for a row lock, `10000` ms by default: MariaDB gets `innodb_lock_wait_timeout` in whole seconds,
  rounded up, and PostgreSQL gets `lock_timeout`. The environment variable is
  `SURF_DATABASE_POOL_LOCK_TIMEOUT_MILLIS`, and the value must lie in `1..2147483647`. Before, a
  statement waited as long as the server setting allowed: 50 s by default on MariaDB, without limit
  on PostgreSQL. Now it fails once the timeout has passed. The Flyway connections keep the server
  settings, so a migration still waits for running transactions.
- **`updated_at` trigger on PostgreSQL.** A table of `AuditableTable` or `AuditableULongIdTable`
  gets a `BEFORE UPDATE` trigger `<table>_set_updated_at`, which calls `surf_set_updated_at()`.
  Before 2.4.0 the library dropped the trigger right after it created it, so `updated_at` never
  changed on an update. Tables that exist already do not get the trigger.

For every service that keeps its database:

1. Back up the database. The fixes below rewrite rows, and the library cannot undo them.
2. Find the surf-database-r2dbc version that wrote the data. `withSurfDatabaseR2dbc(…)` ignored
   its version argument and resolved the newest release, so read the version from the dependency
   report of the build that produced the deployed jar, or from the pin in
   `surfMicroservice { database { version = … } }`. The 3.x services usually ran 2.3.x, so trust
   the resolved version. From 2.4.0 on, the UTC session, `READ COMMITTED` and the trigger already
   applied, so skip steps 3 and 4.
3. Convert the time columns that the README table lists, once per column, in a session with the
   time zone `UTC`. Do it before 4.0 writes to the table, or limit it with a `WHERE` clause to the
   rows of the old version, so that it does not shift the new values. On MariaDB, check first that
   `CONVERT_TZ` knows the named zones and which columns carry `ON UPDATE CURRENT_TIMESTAMP`: the
   README explains both, and a fix that ignores them loses values or changes `updated_at`.
4. On PostgreSQL, create the missing trigger on every audit table after step 3. Created before it,
   the trigger sets `updated_at` on every fixed row:

   ```sql
   CREATE TRIGGER <table>_set_updated_at BEFORE UPDATE ON <table>
       FOR EACH ROW EXECUTE FUNCTION surf_set_updated_at();
   ```

5. If a MariaDB service from before 2.4.0 relied on reading uncommitted rows, restore
   `READ UNCOMMITTED` as above. Otherwise keep `READ COMMITTED`.
6. Look for transactions that hold a row lock for longer than 10 s, such as batch jobs and manual
   sessions. Shorten them, or raise `pool.timeouts.lock-timeout-millis` in `database.yml` or the
   environment variable above.

**The connection pool.** `surf-api-database-r2dbc` bundles upstream r2dbc-pool
1.0.3.RELEASE with [the patches in vendor/r2dbc-pool-Patches](vendor/r2dbc-pool-Patches/README.md),
on reactor-pool 1.2.10. A service needs no code change, but an existing `database.yml` keeps its
`pool.sizing.initial-size`, which 3.x generated as `10`: set it to `default`, or set
`SURF_DATABASE_POOL_INITIAL_SIZE=1`. The pool now behaves differently when a call fails or is
cancelled:

- A statement whose coroutine is cancelled while its transaction begins, sets a savepoint, commits
  or rolls back costs the connection: the pool closes it and opens a new one. Before, the connection
  could return to the pool with the transaction open and pass it to the next borrower.
- After a failed begin, commit or rollback, after a savepoint, and while the connection is not in
  auto-commit mode, for example after `setAutoCommit(false)`, the release rolls back. If the
  rollback fails, the pool closes the connection instead of returning it.
- A cancel that arrives while the pool prepares a connection, such as `max-acquire-time-millis`
  elapsing, closes the connection instead of returning it.
- Code that uses the connection factory of the database directly: cancelling a subscription after
  it received the connection closes the connection, unless the cancel comes from inside `onNext`,
  as `Flux.next()` and `awaitFirst()` send it. Before, such a cancel returned a connection that was
  still in use. A second `close()` of a connection completes instead of throwing. A `flatMap`
  mapper on `create()` that throws synchronously now keeps the connection acquired, so consume
  `create()` with `usingWhen`. The pool does not restore the auto-commit mode: the next borrower
  of a connection left in manual-commit mode must commit, or `close()` rolls its work back.
- A driver that throws while the pool validates a connection, or a cancelled `close()`, no longer
  takes a connection from the pool for good.

**The microservice name.** Give the service the name it had at 3.x: set `SURF_MICROSERVICE_NAME`
or `spring.application.name` to the value of the old `Microservice.name`, because the default
derived from the application class can differ. The name keys data that outlives the process. It
names the database pool and the migration history table `flyway_schema_history_<name>`, where
hyphens become underscores, and it owns the stored replies of `@NatsTransactional` services. Under
a new name, the history table starts empty and Flyway applies every migration again, and a retried
call no longer finds its stored reply, so its handler can run a second time.

**The NATS client name.** At 3.x a microservice created its own client, for example
`NatsClient.create("punish-service")`. In 4.0 the context names the client after the microservice,
so the default is `punish` if that is the microservice name. The client name is the queue group of
`ANY_INSTANCE` listeners and the origin of published events (`<client name>@<instance id>`).
Service queue groups come from the contract, and durable consumers do not use the client name.
The stored replies of `@NatsTransactional` services belong to the microservice name, as before.

A service whose old client name differs from its microservice name joins another queue group, and
its events carry another origin, so a listener that filters on the origin `punish-service@…` stops
matching them. To keep the old name, declare a `NatsClient` bean permanently. A bean of the
application wins over the client of the context, and every service proxy, service and listener
uses it:

```kotlin
@Bean(destroyMethod = "close")
fun natsClient(): NatsClient = NatsClient.create("punish-service")
```

Do not set `SURF_MICROSERVICE_NAME` for this: it also renames the database pool, the migration
history table `flyway_schema_history_<name>` and the owner of the stored replies.

**Added.** `MigrationSpec.classNames(vararg binaryNames)` loads exactly the named migration
classes. `SurfProperties.CONFIG_DIRECTORY` names the directory property.

Section 13 lists the plugin ids and coordinates. The version of `surf-api-database-r2dbc` defaults
to the major version of the plugin followed by `.+`, for example `4.+`. A pin such as
`surfMicroservice { database { version = "2.4.2" } }` names a coordinate that no longer exists, so
remove it or set a 4.x version.

## 15. Plugin classes and the plugin build

### The main class carries no logic

A plugin's logic lives in its beans. The main class only connects the platform's lifecycle to the
plugin's Spring context, and its lifecycle methods are `final`:

| Platform | Base class | Lifecycle |
|---|---|---|
| Paper | `SurfPaperPlugin` and `SurfPaperBootstrapper` (`dev.slne.surf.api.paper.plugin`) | `onLoad`, `onEnable`, `onDisable` and `bootstrap` are `final`. |
| Velocity | `SurfVelocityPlugin` (`dev.slne.surf.api.velocity.plugin`) | Guice's member injection loads the plugin after its constructor; surf-api enables it in its `ProxyInitializeEvent` handler and disables it in its `ProxyShutdownEvent` handler. |
| Minestom | `SurfMinestomPlugin` (`dev.slne.surf.api.minestom.plugin`) | The overridable `onLoad`, `onEnable` and `onDisable` are removed. |

Move the code of your old `onLoad`, `onEnable` and `onDisable` overrides, and of mccoroutine's
`onLoadAsync`, `onEnableAsync` and `onDisableAsync`, into `SurfLifecycle` beans:

```kotlin
@Repository
class ShopRepository {
    suspend fun warmUp() {}
}

@Service
class ShopLifecycle(private val shops: ShopRepository) : SurfLifecycle {
    override suspend fun onEnable() {
        shops.warmUp()
    }
}
```

The surf Gradle plugins generate the main class, `GeneratedSurfPlugin`, for Paper, Velocity and
Minestom, and on Paper also the bootstrapper, `GeneratedSurfBootstrapper`. Delete your own main
class unless you need one. A plugin that keeps its own class names it in the build script:
`mainClass(…)` and `bootstrapper(…)` in `surfPaperPluginApi { }`, `main` in
`velocityPluginFile { }` or `minestomPluginFile { }`. The class extends the base class of its
platform; `checkSurfPluginClasses` fails `check` and the jar tasks otherwise.
`verifyPluginClasses = false` turns the check off. 3.x had no Velocity base class: a plugin's main
class extended nothing and handed its injected `PluginContainer` to the component API, the only
owner that the component API accepted on Velocity. `SurfVelocityPlugin` has a no-argument
constructor, so a Velocity class takes only what it needs itself. The generated
`velocity-plugin.json` declares `surf-api-velocity` as a dependency, so Velocity creates the plugin
after surf-api:

```kotlin
// before
class ShopPlugin @Inject constructor(val proxy: ProxyServer, val container: PluginContainer) {
    init {
        surfComponentApi.load(container)
    }
}
// after
class ShopPlugin @Inject constructor(val proxy: ProxyServer) : SurfVelocityPlugin()
```

The plugin's context is built once the constructor and the property initializers finished, so the
plugin instance is complete when beans receive it. `@Inject` fields and methods of the subclass are
injected after the context loaded.

`generatePluginClass = false` turns generation off for a module that applies a platform plugin but is
not a plugin itself.

### Component scanning and the base package

Spring scans the plugin's own jar, starting at the plugin's **base package**. The Gradle plugin
computes it as the longest common package of the main sources and puts the generated classes
there. Set `basePackage` in the platform block when the sources share no package, or only one that
contains surf-api's own, such as `dev.slne` or `dev.slne.surf`; the build rejects those. With a named
class, the scan starts at that class's package (on Paper, the bootstrapper's), and `basePackage` has
no effect. The build warns when that package misses part of the sources.

### Plugin dependencies and exports on Paper

A plugin that injects another surf plugin's beans declares it with `surfPluginDependency("NAME")`, or
`softSurfPluginDependency("NAME")` when the plugin also runs without it, in `surfPaperPluginApi { }`.
Replace `NAME` with the other plugin's name. Both register the plugin as bootstrap and server
dependency, loaded before, with joined class path. Declare plugins that are not surf plugins with
`bootstrapDependencies { }` and `serverDependencies { }` as before. The Gradle plugin adds surf-api
and CommandAPI as required server dependencies itself.

A plugin exports a bean by implementing an interface annotated with `@PluginApi`. Only plugins that
declare the provider as a direct dependency see the export; every other bean stays private to the
plugin. For the export rules, see the Exports section of
[docs/spring-migration.md](docs/spring-migration.md).

On Paper, each plugin also has a **bootstrap context**, built in Paper's bootstrap phase. It holds
only the plugin's beans that implement `SurfBootstrapLifecycle` or carry `@BootstrapComponent`. A
bootstrap bean must not use the Bukkit server API or the API of a plugin that is not a bootstrap
dependency. Of surf-api's own beans, it sees only surf-api's bootstrap components.

### The plugin instance is a bean

The plugin's main object is the primary bean of its plugin's context on Paper, Velocity and
Minestom. Spring injects its `@Autowired` fields and setters, runs the `Aware` callbacks,
`@PostConstruct` and every `BeanPostProcessor` on it, and runs `@PreDestroy` and
`DisposableBean.destroy()` when the context closes. Spring does not call an inferred `close()` or
`shutdown()` method. A plugin that cleans up in a disable hook and again in `@PreDestroy` or
`destroy()` cleans up twice.

Inject the instance by its concrete type, or as `org.bukkit.plugin.Plugin` on Paper.

### Platform beans in every context

surf-api registers three beans that 3.x did not have:

- `surfPluginLogger`, the plugin's `ComponentLogger`, in every full plugin context on Paper,
  Velocity and Minestom. It also satisfies an injection of `org.slf4j.Logger`. It is a fallback
  bean: a `Logger` or `ComponentLogger` bean that the plugin declares itself wins, so an existing
  logger bean keeps working without `@Primary`.
- `surfBukkitServer`, the `org.bukkit.Server`, in surf-api's root context on Paper. Every plugin
  context can inject it. A plugin that declares its own `Server` bean now has two candidates and
  marks its own `@Primary` or injects it with `@Qualifier`.
- `surfApiPlugin`, surf-api's own `Plugin`, in surf-api's root context on Paper. It is a fallback
  bean, so `Plugin` in a plugin context still resolves to the plugin itself; only a
  `List<Plugin>` or `ObjectProvider<Plugin>` injection also sees it.

### Build checks and compiler settings

- **The platform plugins add surf-api at their own version.** The Paper, Velocity, Minestom,
  Minestom server, standalone and core plugins add the platform api, `withSurfRedis()` and the
  Minestom server features at the version of the plugin, so `4.0.0` of the plugin compiles against
  `4.0.0` of the api and not against whatever release is newest. Raise the plugin version to move
  to a newer api. The microservice plugin keeps the major version followed by `.+` for its own
  modules (section 14). Section 2 explains how to pin a build that is not migrated yet.
- **The platform plugins add no repositories.** They used to add `mavenCentral()`,
  `gradlePluginPortal()`, the surf-api repository and PaperMC to every project, plus the Canvas
  repository for `useCanvasMc()` and the Minestom snapshot repository on Minestom. A project
  repository wins over the settings repositories under the default `PREFER_PROJECT` and fails the
  build under `FAIL_ON_PROJECT_REPOS`, so a build that declared its repositories in
  `dependencyResolutionManagement { repositories { } }` still resolved surf-api from the plugin's
  repositories, a remote 3.x release in the worst case. Declare what the build needs yourself,
  preferably in `settings.gradle.kts`:

  | Repository | Declare it when |
  | --- | --- |
  | `mavenCentral()` | always |
  | `https://reposilite.slne.dev/public/` (`slne-repository-public`) | always: surf-api and surf-core |
  | `https://repo.papermc.io/repository/maven-public/` | the project builds a Paper plugin |
  | `https://maven.canvasmc.io/snapshots` | the project calls `useCanvasMc()` |

  The helpers `slnePublic()`, `canvasMaven()`, `slneReleases()` and `slnePrivate()` in
  `dev.slne.surf.api.gradle.util` stay available for a project's `repositories { }` block.
  `minestomSnapshots()` is removed; section 19 explains why a Minestom project needs no snapshot
  repository. `gradlePluginPortal()` is no longer on the project's repositories; declare it only
  when a project dependency, not a plugin, comes from there.

  A Paper plugin with `generateLibraryLoader(true)` still needs the repositories of its runtime
  libraries in the project's own `repositories { }`. plugin-yml writes only those, plus the Maven
  Central proxy, into `paper-libraries.json` and ignores the settings repositories. A library from
  the surf-api repository, PaperMC or Canvas fails to resolve on the server otherwise, although
  the build succeeds.

  The removed `CommonSurfPlugin.applyRepositories0` hook (`protected open`) has no replacement: a
  subclass declares repositories in its build or settings instead.
- **Spring ships inside surf-api.** A Paper, Velocity or Minestom plugin compiles against it with
  `compileOnly` and must not bundle it. `checkNoBundledSpring` runs with `check` and before the
  shadow jar tasks. It fails when the shadow jar would bundle unrelocated `org/springframework/`
  classes, whether they come from a Spring coordinate or inside another artifact, such as a fat jar.
  The failure names the artifact. `allowBundledSpring = true` in the platform block turns the check
  off.
- **`checkInternalApiUsage` fails the build when plugin code uses internal API.** It runs with
  `check` and reads the bytecode of the main classes. A reference fails when the referenced
  declaration of a dependency, or a class enclosing it, carries an annotation that is itself
  annotated `@InternalAPIMarker`: `@InternalSurfApi`, `@InternalRedisAPI`,
  `@InternalMicroserviceApi` or another plugin's own marker. An inherited member counts where it is
  declared, so a call to an internal member of a public base class fails too, and so does a call
  that relies on an internal function's or constructor's default arguments.
  `@PublishedSurfApi` declarations and references between the project's own classes pass;
  `@OptIn` does not exempt a reference. Replace the internal calls with public API. A surf library
  built against that internal API allows the marker in the platform block:
  `allowInternalApi("dev.slne.surf.api.shared.api.util.InternalSurfApi")`. The check covers
  `@InternalNatsApi` too, because the JVM target applies `@InternalAPIMarker` to it; a library that
  opts into it allows `dev.slne.surf.nats.InternalNatsApi` the same way.
- **`withApiValidation()` no longer excludes `@InternalSurfApi` from the ABI dump.** Pass the
  markers to exclude: `withApiValidation("com.example.InternalExampleApi")`. Without arguments the
  dump keeps every public declaration.
- **The plugin file's website defaults to the `origin` Git remote.** `paper-plugin.yml`'s `website`
  and the `url` of `velocity-plugin.json` and `minestom-plugin.json` take, in this order, the value
  set in the build script, the `url` Gradle property and the `origin` remote as an `https` URL:
  `git@github.com:org/repo.git` becomes `https://github.com/org/repo`, and credentials, port and
  `.git` are dropped. Set the property or the value explicitly to publish another URL. Paper reads
  `url` through `providers.gradleProperty` like Velocity and Minestom, so `ext.url` in a build
  script and `url` in a subproject's own `gradle.properties` no longer count; use the root
  `gradle.properties`, `-Purl=...` or the `paper { website = ... }` block.
- **The surf Gradle plugins apply `kotlin("plugin.spring")` and set `javaParameters = true`.**
  Classes annotated with Spring stereotypes are open, and constructor parameter names reach the
  bytecode.
- **`surf-api-processor` is removed.** The surf Gradle plugins no longer add it to the `ksp`
  configuration; they still apply the KSP Gradle plugin. Its only remaining job, the NMS provider
  index under `META-INF/surf-api/nms-providers`, is gone with the provider (section 20).

### Gradle plugin DSL

The Gradle plugin compiles with `explicitApi()`. Its public surface is the `surf<Platform>Api`
extensions with their DSL types, the `testing { }` extension, the plugin file extensions
(`velocityPluginFile { }`, `minestomPluginFile { }`), the repository helpers and
`registerRequired`/`registerSoft`. Everything else is internal.

- **`publishingUrl(value, repoName)` is removed** from every `surf<Platform>Api` block. It set two
  properties that nothing has read since a 3.x release, so a call had no effect. Declare the
  repository in `publishing { repositories { slneReleases() } }` instead.
- **`basePackage`, `generatePluginClass`, `verifyPluginClasses` and `allowBundledSpring` live only
  in the extensions of plugin projects**: `surfPaperPluginApi`, `surfVelocityApi` and
  `surfMinestomApi`, through the new `SurfPluginClassSettings` interface. They are gone from
  `CoreSurfExtension`, and with it from the core, standalone, raw Paper and Minestom server
  blocks, where they did nothing.
- **`downloadLibraries` and `downloadSurfModules` of `surfMinestomServerApi` are replaced by
  `libraryMode`**, a `MinestomLibraryMode`. The old pair allowed `downloadSurfModules = true`
  without `downloadLibraries`, which only logged a warning and shaded everything.

  | Before | After |
  | --- | --- |
  | `downloadLibraries = true` (default) | `libraryMode = MinestomLibraryMode.DOWNLOAD_THIRD_PARTY` (default) |
  | `downloadLibraries = true`, `downloadSurfModules = true` | `libraryMode = MinestomLibraryMode.DOWNLOAD_ALL` |
  | `downloadLibraries = false` | `libraryMode = MinestomLibraryMode.SHADE_ALL` |
- **The Gradle property `surf.database.version` is renamed** to
  `surf.microservice.database.version`, like `surf.microservice.database.enabled` and
  `surf.microservice.reliability.enabled`. The microservice plugin ignores the old name and builds
  against the newest release of its major version, so rename a pin in `gradle.properties` or on the
  command line.
- **Implementation types are internal.** A build script or convention plugin that named one of
  them no longer compiles: `SurfApiPlatform`, `GeneratedPluginClass`, `SurfPluginDependency`,
  `CommonSurfPlugin`, `CommonSurfPluginWithPluginFile`, the plugin classes, the plugin file DTOs,
  `GeneratePluginFile`, `GenerateLibrariesLoaderTask`, `LibrariesLoaderGenerator`,
  `PaperLibraryLoaderClassName`, `InvalidPluginFileException` and `invalidPluginFile`, and the
  types of the tasks that the plugins register (`computeSurfBasePackage`,
  `generateSurfPluginClasses`, `checkSurfPluginClasses`, `checkNoBundledSpring`,
  `checkInternalApiUsage`, the microservice main class detection). The surf-nats plugin hides its
  generator, compatibility checker, schema loading (`LoadedSchema`, `loadSchema`,
  `BundledProtos`) and the types of its three tasks and their base class `ProtoInputsTask` the
  same way, and `typeMappings` of `surfNats { }` with `TypeMapping`; add mappings with
  `mapType(...)`. The tasks keep their names.

### Spring Boot conditions

Every runtime now ships `spring-boot` and `spring-boot-autoconfigure`, and the surf-api api
modules export them for compilation like Spring itself. Plugins can use Boot's conditions, such as
`@ConditionalOnClass`, `@ConditionalOnBean` and `@ConditionalOnProperty`, and import
auto-configurations with `@ImportAutoConfiguration(classes = [...])`; no Spring Boot application
runs. The rules, in the `surf-api-components` skill:

- `@ConditionalOnProperty` reads system properties and environment variables only.
- `@ConditionalOnMissingBean` on a component-scanned class fails the plugin's start, because the
  condition would always remove the class. Annotate the class with `@Fallback` or declare it from
  a `@Bean` method.
- Classes annotated with `@AutoConfiguration` are never component-scanned; import them.
- A failed start that Spring Boot's failure analyzers recognize carries their description and
  action in a `ContextFailureAnalyzedException` inside the `PluginContextException`.
- `surf-api-standalone-testing` adds `surfContextRunner()` and brings `spring-boot-test` and
  AssertJ.

### Standalone programs

`spring-boot` on a standalone program's class path turns off log4j's own shutdown hook. The
shutdown hook of `SurfApiStandaloneBootstrap.enable()` shuts log4j down after surf-api; a program
that passes `registerShutdownHook = false` and uses log4j calls `LogManager.shutdown()` itself.

`SurfApiStandaloneBootstrap.bootstrap()` takes an optional `application`; with one, the root
context also hosts the application's beans. `SurfApiStandaloneBootstrap.adopt(context,
application)` makes a Spring Boot program's own context surf-api's root context. Both take a
`StandaloneApplication(name, basePackages, classLoader, dataDirectory)` from
`dev.slne.surf.api.standalone`. It replaces the `PluginDescriptor` of `surf-api-spring-impl`, which
is internal to surf-api now: pass the program's name, the packages to scan, its class loader and
its data directory (`null` for none).

Every public declaration of `surf-api-spring-impl` carries `@InternalSurfApi` now. The types an
application implements or catches moved to `surf-api-spring-api` and keep their package
`dev.slne.surf.api.spring.context`, so no import changes:

| Type | Use |
|---|---|
| `ContextPhaseListener` | A bean that runs after the enable hooks and before the disable hooks. |
| `PluginContextException` | Thrown when a plugin's context cannot be built. |
| `ContextFailureAnalyzedException` | The cause of that failure when a Spring Boot failure analyzer recognizes it; a root context throws it directly. |

The constructors of both exceptions are internal: catch them, never throw them.
`ContextContributor`, `SurfRootContext`, `SurfContextManager`, `PluginContext`,
`PluginBootstrapContext`, `PluginExport`, `surfCoroutineScope`, `COROUTINE_SCOPE_BEAN`,
`findAnnotatedClasses`, `findAnnotatedInterfaces` and `registerFallbackInstance` stay in
`surf-api-spring-impl`; a program that references one fails `checkInternalApiUsage`.

`SurfStandaloneApiImpl` and `SurfStandaloneInstance` are internal and left the API dump. The dump of
`surf-api-standalone-impl` holds `SurfApiStandaloneBootstrap` (with `LIFECYCLE_PHASE`) and
`StandaloneApplication`; code that called the lifecycle of the two classes goes through
`SurfApiStandaloneBootstrap`.

`enable()` runs once per `bootstrap()`; a second call throws `IllegalStateException`. A root that
`adopt` prepared enables itself when its context starts, so `enable()` throws there as well; remove
the call.

surf-api's own root components without an explicit bean name are named by their fully qualified
class name. An application's components keep Spring's short names, so a class of the same simple
name, such as `UuidSerializer`, no longer collides with surf-api's. Inject surf-api's beans by type
rather than by a derived bean name.

`SurfApiStandaloneBootstrap.enable()` registers the root context's beans with `@SurfEventHandler`
methods on the event bus, and `shutdown()` unregisters them; a microservice gets the same through
`adopt`. Remove your own `registerListeners` and `unregisterListeners` calls for these beans;
otherwise every handler fires twice.

## 16. mccoroutine was removed

surf-api no longer ships or exposes mccoroutine on Paper or Velocity. `SuspendingJavaPlugin`, the
plugin scope, `launch` and the entity, region and global-region dispatchers have replacements in
surf-api:

| mccoroutine | 4.0 |
|---|---|
| `SuspendingJavaPlugin`, `onEnableAsync` and the other suspending phases | `SurfPaperPlugin` and `SurfLifecycle` beans (section 15) |
| Velocity: mccoroutine's `SuspendingPluginContainer` and its suspending listener registration | Delete them; `SurfVelocityPlugin` needs no initialisation and Velocity's `register` takes a `suspend` `@Subscribe` method as it is. The handler runs in the `CoroutineScope` of the plugin whose class loader defined the listener's class, which dispatches on `Dispatchers.Default`, and is cancelled with that scope. A listener of no plugin runs in surf-api's own scope. Move the suspending phases into `SurfLifecycle` beans (section 15). |
| `plugin.scope`, `plugin.launch { }` | Inject `CoroutineScope` and call `scope.launch { }`. A paginated view loads its page with `suspendSource(scope)` on that scope; the page is rendered on the viewer's thread whatever the scope's dispatcher. |
| `plugin.entityDispatcher(…)`, `plugin.regionDispatcher(…)`, `plugin.globalRegionDispatcher` and mccoroutine's other dispatchers | Inject `PaperDispatchers` (`dev.slne.surf.api.paper.coroutine`) and use `entity(entity)`, `region(…)`, `main` or `async`. |
| `forEachPlayerInRegion(SuspendingPlugin, …)` | `forEachPlayerInRegion(Plugin, …)` |

Each plugin context holds its own `CoroutineScope` bean. It has a `SupervisorJob`, is cancelled
when the plugin is disabled, and dispatches on `Dispatchers.Default` by default, where mccoroutine's
`plugin.scope` dispatched on the server thread. Work on an entity, a player included, asks for the
thread that owns it:

```kotlin
@Service
class Rewards(private val scope: CoroutineScope) {
    fun reward(player: Player) {
        scope.launch {
            val amount = loadAmount(player.uniqueId)
            player.withEntity {
                it.giveExp(amount)
                it.updateInventory()
            }
        }
    }

    private suspend fun loadAmount(id: UUID): Int = 10
}
```

`entity.withEntity { }` runs a non-suspending block on the thread that owns the entity. If the
entity is removed or the plugin disabled before the block runs, the block never runs and the call
throws a `CancellationException`. A dispatcher of `PaperDispatchers` behaves the same way: when
Paper cannot run a block, because the plugin is disabled or the entity was removed, it cancels the
coroutine. `PaperDispatchers.main` is the server thread on Paper and the global region on Folia and
SurfCanvas, which owns no player, entity or chunk. Run work on those with `withEntity`,
`entity(entity)` or `region(…)`, and keep `main` for work that needs only the global tick thread.

`Int.ticks` converts ticks to a `Duration`, 50 ms per tick, on Paper and Minestom alike. It is
wall-clock time; `delayTicks(n)` waits for ticks that pass (section 20).

On Paper, the default scope of the suspending command executors and arguments is the declaring
plugin's scope with its main dispatcher. An executor whose sender is an `Entity`, a `Player`
included, now runs on `PaperDispatchers.entity(sender)`; before, every executor ran on the main
dispatcher. On Paper both are the server thread. On Folia and SurfCanvas the main dispatcher is the
global region, which owns no player, so the body of an executor could not touch the sender's
inventory, location or world; it now runs on the thread that owns the sender, and resumes there
after every suspension point. The executors of other senders, such as the console, and
`SuspendCustomArgument` still run on the main dispatcher, and a `scope` passed to an executor is
used as it is.

An executor on an entity dispatcher is cancelled at the next resumption once the entity is removed,
for example when the player quits; before, it ran to completion on the main dispatcher. Code after a
suspension point, such as the log line after a repository call, no longer runs for a player who
disconnected meanwhile. Work that has to finish after the player left runs in
`withContext(NonCancellable)` or on a dispatcher that is not bound to the entity, or the executor
takes an explicit `scope`.

The public `extractCallingPluginScopeOrThrow` is removed; the executors find the scope themselves.
On Velocity and Minestom, the suspending executors, and Velocity's `SuspendCustomArgument`, default
to a shared surf-api scope that belongs to no plugin. To run them in the plugin's scope, pass the
injected `CoroutineScope` as their `scope` argument.

Velocity's `SuspendCustomArgument` cancels the pending suggestion coroutine of a source when the
source sends a newer tab-complete request, and when the player disconnects. A provider that must not
be cut short has to shield its work with `NonCancellable`.

On Paper and Velocity, `SuspendCustomArgument` parses lazily on the first `await()`, as on Minestom.
Before, the parse started while CommandAPI parsed the command line, so tab completion of a later
argument ran it too. Read the value with `await()`: `getCompleted()`, `isCompleted` and
`asCompletableFuture()` on a value that nobody awaited never complete, and a parser with side
effects no longer runs for tab completion. The parse runs under a job of its own, so cancelling the
scope the argument runs in (on Paper the plugin scope by default) does not cancel a parse.

Uncaught failures in a plugin's scope are logged by the commons-logging logger `surf-coroutines`
with the message `Unhandled exception in a coroutine of '<plugin>'`, and the scope's
`CoroutineName` is `surf-<plugin>`. On Minestom, `<plugin>` is the plugin id. Minestom's 3.x scope
was named `plugin-<id>` and logged through the plugin's `ComponentLogger`. Log filters and appenders
keyed on that logger name have to match `surf-coroutines` or the plugin id in the message. A
Minestom plugin without a jar of its own runs its scope's coroutines with the server class loader
as thread context class loader.

### `@Scheduled` runs in the plugin's scope

Every plugin context processes Spring's `@Scheduled` methods without `@EnableScheduling`, so
repeating Bukkit or mccoroutine tasks become annotated bean methods. A plugin that already declares
`@EnableScheduling` keeps working; surf-api replaces the processor it declares with its own. The
behaviour differs from plain Spring:

- Tasks start after the `onEnable` hooks, not when the context refreshes, and stop before the first
  `onDisable` hook.
- Every task runs inside the plugin's `CoroutineScope`. A method without `scheduler` runs on the
  scope's dispatcher, `Dispatchers.Default`, not on a `taskScheduler` bean or Spring's
  single-threaded fallback. `scheduler` selects `SurfSchedulers.DEFAULT` or `SurfSchedulers.IO`
  (`dev.slne.surf.api.spring`), or on Paper `PaperSchedulers.GLOBAL_REGION`
  (`dev.slne.surf.api.paper.coroutine`) for the server thread. A `TaskScheduler` bean the plugin
  declares is used only when `scheduler` names it, and is marked `@Primary` if the plugin injects
  `TaskScheduler` unqualified.
- Methods may suspend and need no Reactor on the class path. Such a method takes no parameters. Its
  `fixedDelay` waits for the run to complete, and its `fixedRate` skips the starts a long run missed
  and never overlaps runs.
- A `fixedRate` method that does not suspend also skips missed starts instead of catching up, and a
  failing run is logged without ending the task.

## 17. Configuration, listeners and commands as beans

### Configuration

Declare a plugin's config file with `@SurfConfig` and inject a `ConfigHandle`:

```kotlin
@ConfigSerializable
@SurfConfig("shop.yml")
data class ShopConfig(val discount: Double = 0.0)

@Service
class Pricing(private val config: ConfigHandle<ShopConfig>) {
    fun price(base: Double) = base * (1 - config.value.discount)
}
```

The path is relative to the plugin's data folder, and its extension picks the format: `.yml` or
`.yaml` for YAML, `.json` for JSON. The file is read, migrated and written back with its defaults
when the plugin's context starts, so a broken file fails the plugin's start. `ConfigHandle` offers
`value`, `reload()`, `edit { }`, `update { }` and `save()`. `@SurfConfig` also works as a
meta-annotation on an annotation of your own.

A plugin declares a serializer for its own types as a `@SurfConfigSerializer` class, which becomes
a bean of the plugin (recipe 6); `surfSpongeConfigSerializers`, `SpongeConfigSerializers` and
`ConfigSerializerRegistrar` are removed. `@SurfConfig(lazy = true)` defers reading the file to the
first access of its handle.

#### Removed configuration API

| Removed | Replacement |
|---|---|
| `SpongeYmlConfigClass`, `SpongeJsonConfigClass` and their base `SpongeConfigClass` (`getConfig`, `edit`, `save`, `reloadFromFile`, `init`, `isInitialized`, `manager`, `migration`, `versionKey`) | `@SurfConfig` with an injected `ConfigHandle`, `configHandle<T>()` or `by surfConfig<T>()`; `ConfigHandles.open` for other files. Recipes below. |
| `SurfConfigApi`: `createSpongeYmlConfig`, `createSpongeJsonConfig`, `createSpongeYmlConfigManager`, `createSpongeJsonConfigManager`, `getSpongeConfig`, `reloadSpongeConfig`, `getSpongeConfigManagerForConfig` and their reified extensions | `ConfigHandles.open<T>(path, format, migrations)`. Nothing tracks configs by class any more; keep the returned handle. |
| `ConfigMigrationBuilder`, `MigrationResult` | `ConfigMigrations` and `configMigrations<T> { }` |
| `SpongeConfigManager` | Internal (`@InternalSurfApi`); use `ConfigHandle` |
| `SpongeConfigSerializers.ComponentSerializer`, `SpongeConfigSerializers.LinkedListSerializer` | Internal; every handle still registers both, so `Component` and `LinkedList` fields keep working |
| `SpongeConfigSerializers` with `registerClassSerializer`, `registerTypeTokenSerializer`, `unregisterSerializer`, `unregisterTypeTokenSerializer`, `buildSerializersModule`, `classSerializers` and `typeTokenSerializers`; its platform subclasses `PaperSpongeConfigSerializers`, `VelocitySpongeConfigSerializers`, `MinestomSpongeConfigSerializer` and `StandaloneSpongeConfigSerializers` | A `@SurfConfigSerializer` class per serializer (recipe 6). Nothing is registered at runtime any more, and nothing can be unregistered. |
| `ConfigSerializerRegistrar`, which earlier 4.0 snapshots offered | A `@SurfConfigSerializer` class per serializer (recipe 6) |
| `DoubleOr.Disabled.Serializer` | Internal, like the serializers of the other helper types; they still apply to every config file |
| `ConfigDuration` as a data class: `copy`, `component1()`, `component2()`, `rawValue` and the constructor `ConfigDuration(value, rawValue)` | `ConfigDuration` is a final class with `ConfigDuration(value)`, `parse` and `format`; equality compares the duration only. `copy(value = …)` kept the old `rawValue`, so `update { }` saved the old text. Build a new `ConfigDuration` instead. |
| `DurationOrDisabled.isDisabled()` | `!isEnabled()`, or `test { }` to check the duration. `DurationOrDisabled.of(duration)` builds an enabled value. |
| `IntOr.isDefined()` on the interface, which `IntOr.Disabled` inherited | `IntOr.Default.isDefined()`; on `IntOr.Disabled` use `isEnabled()` |
| `Companion` of each of the 23 constraint annotations (`NotBlank.Companion`, `Range.Companion`, `MaxDuration.Companion`, …), which held internal factories only | Nothing. The factories are top-level internal objects, and the annotations keep their parameters. The `surf-api-config-api` ABI dump loses the 23 `Companion` fields and `$Companion` classes. |
| `YamlConfigFileNamePattern`, `JsonConfigFileNamePattern` | Nothing; `ConfigHandles.open` takes any path |
| The fallback that read config classes annotated with Configurate's original `org.spongepowered.configurate` packages | Nothing. surf-api still relocates Configurate to `dev.slne.surf.api.libs.configurate`, and the surf-api Gradle plugins relocate it in a plugin's jar as well. Opening a config class whose annotations were not relocated fails with a `LoadConfigException` that names them. |
| `dev.slne.surf.api.config.manager.LoadConfigException` and `dev.slne.surf.api.config.manager.SerializationConfigException`, with their constructors that took a `ConfigurateException` or a `SerializationException` | The same names in `dev.slne.surf.api.config`, both subclasses of the new sealed `ConfigException`. Their constructors `LoadConfigException(String)`, `LoadConfigException(ConfigurateException)` and `SerializationConfigException(SerializationException)` become `(message, cause = null)`. Update the imports. |
| `java.io.UncheckedIOException` thrown by `ConfigHandle.save()`, `reload()`, `edit { }` and `update { }` | `SaveConfigException` for a file that cannot be written, `LoadConfigException` for a file that cannot be read or migrated, and `SerializationConfigException` for a value that does not match its class. |
| `DatabaseConfig.load(configApi, directory, fileName)`, `SurfDatabaseAutoConfiguration.surfDatabaseConfig(configApi, environment)` | `DatabaseConfig.load(directory, fileName)`, or the `DatabaseConfig` bean of `SurfDatabaseAutoConfiguration`, whose `surfDatabaseConfig` method is internal |

Behaviour changes:

- `ConfigHandle.reload()` no longer writes the file back. It writes only when a migration changed
  the file, and it takes an optional `validate` check (recipe 5).
- `ConfigHandle.reload()` on an emptied file keeps the current value and logs a warning instead of
  installing the defaults. Opening a missing file still writes the defaults.
- `ConfigHandle` is `AutoCloseable`. A closed handle keeps its last `value` and rejects every other
  call. The handles of `@SurfConfig` classes close with their plugin's context.
- surf-redis, surf-nats and surf-database-r2dbc read their `config.yml` and `database.yml` once
  through `ConfigHandles.open`. The files and keys are unchanged.
- A plugin's serializers apply only to its own config files. Through `surfSpongeConfigSerializers`,
  every plugin registered into one shared registry, so a serializer of one plugin also applied to
  the files of all others.
- Among surf-api's own serializers, the one for the most specific type wins. A `NamespacedKey`
  field is now read by the `NamespacedKey` serializer instead of the `Key` serializer, and a
  `Material` field by the `Material` serializer, which writes the namespaced key such as
  `minecraft:stone` and reads legacy names as well.
- A config file asks its serializers in this order: the ones it names, the plugin's `applyToAll`
  serializers, Configurate's object mapper for a `@ConfigSerializable` class, then surf-api's root
  defaults. A serializer you name for a `@ConfigSerializable` class still wins.
  - On Paper, a `@ConfigSerializable` class that also implements Bukkit's
    `ConfigurationSerializable` goes through the object mapper, as in 3.x, and reads a 3.x file
    unchanged. Bukkit's serialization applies only to a `ConfigurationSerializable` type without
    `@ConfigSerializable`, such as `Location`.
  - A `@ConfigSerializable` enum is read by the root enum serializer, as in 3.x, because the object
    mapper cannot build an enum.
- On Paper, a `Location` in a config keeps Paper's form, and reading it resolves the world, as in
  3.x. Paper loads an eager `@SurfConfig` before any world exists, so a `Location` there fails the
  plugin's start. Declare the new `dev.slne.surf.api.paper.config.type.ConfigLocation` instead: it
  is stored with the same keys, keeps the world key and resolves the world in `toLocation()`;
  `ConfigLocation.of(location)` converts back.
- `ConfigHandle` gained `load()`. A class that implements `ConfigHandle` itself implements it too.
- `IntOr` and `DoubleOr` are sealed interfaces. `Default` and `Disabled` are the only subtypes; a
  class of your own that implements either no longer compiles.
- The three-state config types answer one predicate family. Types with `disabled`
  (`DurationOrDisabled`, `IntOr.Disabled`, `DoubleOr.Disabled`) have `isEnabled()` and an inline
  `test { }`. Types with `default` (`BooleanOrDefault`, `StringOrDefault`, `IntOr.Default`,
  `DoubleOr.Default`) have `isDefined()`, which is new on `BooleanOrDefault`, `StringOrDefault`
  and `DoubleOr.Default`.
- A constraint annotation on a field whose type none of its factories covers, such as `@NotBlank`
  on an `Int` or `@Range` on a `String`, fails the load with a message that names the annotation
  and the type. It was ignored silently before. An eager `@SurfConfig` fails the plugin's start, a
  lazy one its first load. Remove the annotation or move it to a supported field.
- `@NotBlank` and `@Trimmed` accept `StringOrDefault`, and `@NotBlank` rejects a blank explicit
  value there. Before, both skipped such a field without a check.
- A config class whose object mapper cannot be built fails its first load with a
  `SerializationConfigException` that names the cause. For a new file the failure used to surface
  as a `LoadConfigException` saying the config is empty after load.
- Every failure a handle reports is a `ConfigException`, a sealed class in
  `dev.slne.surf.api.config`: `LoadConfigException`, `SerializationConfigException` and the new
  `SaveConfigException`. A caller that catches `UncheckedIOException` around `save()`, `reload()`,
  `edit { }` or `update { }` catches `SaveConfigException` or `ConfigException` instead.
- `edit { }`, `update { }` and `save()` check the value before they write it. Its constraints and
  the post-processors of its class run as they do on a read, and a violation throws a
  `SerializationConfigException`. Before, an in-game change could store a value that failed the
  next start. A rejected or failed write leaves the in-memory value and the file unchanged. The
  check serializes the value and reads it back, so a serializer must be able to read what it just
  wrote at that moment: a Paper `Location` in a world that is not loaded is rejected on write, as
  it already failed on the next read.
- `edit { }` runs its block on a copy of the value and installs the copy once the file is written.
  A reference to `handle.value` taken before the call keeps the old values, and an exception in the
  block changes nothing. Read `handle.value` after the call, as for `update { }` and `reload()`.
  The copy is made by serializing the value and reading it back, so state the file does not store,
  such as a `@Transient` property, is reset in the copy, and `edit { }` fails before the block runs
  if the current value cannot be read back.

#### Recipe 1: static access through a companion

Before:

```kotlin
@ConfigSerializable
data class ShopConfig(val discount: Double = 0.0) {
    companion object : SpongeYmlConfigClass<ShopConfig>(
        ShopConfig::class.java, plugin.dataPath, "shop.yml"
    )
}

val discount = ShopConfig.getConfig().discount
```

After: declare the file, then inject the handle into beans. Code that is not a bean reads it
statically; surf-api finds the plugin's context through the class loader of `ShopConfig`:

```kotlin
@ConfigSerializable
@SurfConfig("shop.yml")
data class ShopConfig(val discount: Double = 0.0)

object Prices {
    private val config by surfConfig<ShopConfig>()

    fun price(base: Double) = base * (1 - config.discount)
}
```

Every read of the delegate returns the current value. `configHandle<ShopConfig>()` returns the
handle itself, for `edit`, `update`, `save` and `reload`. Both work from the moment the plugin's
context starts, bean constructors included, and throw `IllegalStateException` before that and after
the context closed.

#### Recipe 2: a path known only at runtime

Before:

```kotlin
val manager = configApi.createSpongeYmlConfigManager<ArenaConfig>(arenaFolder, "arena.yml")
val arena = manager.config
```

After:

```kotlin
ConfigHandles.open<ArenaConfig>(arenaFolder.resolve("arena.yml")).use { handle ->
    val arena = handle.value
}
```

The caller owns the handle: keep it open while it reads or edits the file, close it afterwards.
Without a format, a `.json` file opens as JSON and any other as YAML; pass a `ConfigFormat` to
override the extension.

#### Recipe 3: loading before the plugin's context exists

Before: `MyConfig.init()` in `onLoad`, or a `Condition` that reads `MyConfig.getConfig()`.

After: a `@SurfConfig` file is loaded while the plugin's context starts, before any `onLoad` hook,
so `init()` calls simply go. Code that runs earlier, such as a Spring `Condition` evaluated during
the component scan, opens the file itself:

```kotlin
val earlyConfig: ConfigHandle<MyConfig> by lazy {
    ConfigHandles.open(plugin.dataPath.resolve("my-config.yml"))
}
```

surf-api's root context must be running, because the serializers come from it. On Paper it starts
in the load phase, so a bootstrapper cannot read a config through surf-api.

#### Recipe 4: lambda migrations and a custom version key

Before:

```kotlin
companion object : SpongeYmlConfigClass<MyConfig>(MyConfig::class.java, folder, "my.yml") {
    init {
        versionKey("meta", "version")
        migration(1, RenameServerVersion)
        migration(3) { node -> node.node("legacy").raw(null) }
    }
}
```

After: declare a `ConfigMigrations<MyConfig>` bean in the plugin. Versions stay explicit and may
leave gaps:

```kotlin
@ConfigSerializable
@SurfConfig("my.yml")
data class MyConfig(val release: String = "1.0.0")

@Configuration
class MyConfigBeans {

    @Bean
    fun myConfigMigrations() = configMigrations<MyConfig> {
        versionKey("meta", "version")
        version(1, RenameServerVersion)
        version(3) { node -> node.node("legacy").raw(null) }
    }
}
```

A root-level version key also fits into the annotation: `@SurfConfig("my.yml", versionKey =
"version")`. Migrations go either into `@SurfConfig(migrations = [...])`, numbered by position, or
into the bean, and so does the version key; declaring either in both places fails the plugin's
start. For `ConfigHandles.open`, pass the same
object as `migrations`.

#### Recipe 5: reloading with validation

Before:

```kotlin
val reloaded = MyConfig.reloadFromFile()
check(reloaded.port in 1..65535)
```

The file was rewritten and the new value installed before the check ran.

After:

```kotlin
config.reload { candidate -> check(candidate.port in 1..65535) { "Invalid port" } }
```

`reload` reads the file into a candidate, migrates it in memory and installs it only when
`validate` returns. If `validate` throws, the old value and the file stay untouched and the
exception propagates.

#### Recipe 6: a serializer for your own type

Before:

```kotlin
surfSpongeConfigSerializers.registerClassSerializer<Price>(PriceSerializer)
```

After: annotate the serializer itself. It becomes a bean of the plugin, so it may inject other
beans, and applies to every config file of the plugin:

```kotlin
@SurfConfigSerializer
class PriceSerializer : ScalarSerializer<Price>(Price::class.java) {
    override fun deserialize(type: Type, obj: Any): Price = Price.parse(obj.toString())

    override fun serialize(item: Price, typeSupported: Predicate<Class<*>>): Any = item.toString()
}
```

- The type comes from the serializer's `TypeSerializer<T>` supertype, generics included, or from
  `type()` of a `ScalarSerializer`. Where it cannot be resolved, name it:
  `@SurfConfigSerializer(type = Price::class)`.
- `@SurfConfigSerializer(applyToAll = false)` limits the serializer to the files that name it:
  `@SurfConfig("shop.yml", serializers = [PriceSerializer::class])`.
- A file asks its named serializers first, then the plugin's `applyToAll` serializers, then
  surf-api's defaults. A plugin serializer for `UUID` therefore replaces surf-api's within the
  plugin. Two `applyToAll` serializers of one plugin for the same type fail its start.
- A Kotlin `object` serializer becomes a `class`: Spring creates the instance.
- For `ConfigHandles.open`, pass the instances:
  `ConfigHandles.open<ShopConfig>(path, serializers = listOf(PriceSerializer()))`.

### Environment variables

Every typed family of `EnvironmentVariables` now has three reads with distinct names, so a
defaulted read can no longer bind to the required overload by mistake. Before,
`env.boolean("DEBUG", false)` compiled as the required read with `sensitive = false` and threw when
`DEBUG` was missing.

| Read | Direct | Delegate |
|---|---|---|
| Required | `xxx(name, sensitive, validation)` | `xxx(sensitive, validation)` |
| Optional, `null` when missing | `optionalXxx(name, sensitive, validation)` | `optionalXxx(sensitive, validation)` |
| Defaulted | `xxxOr(name, default, sensitive, validation)` | `xxxOr(default, sensitive, validation)` |

`Xxx` is `Int`, `Long`, `Double`, `Float`, `Uuid`, `Duration` or `Enum`; the string family is
`required`, `optional` and `stringOr`. The boolean family takes no `sensitive`. Its reads are
`boolean(name, validation)`, `optionalBoolean(name, validation)` and
`booleanOr(name, default, validation)`, and the same three without `name` as delegates.

| Removed | Replacement |
|---|---|
| `string(name, default, sensitive, validation)` | `stringOr(name, default, sensitive, validation)` |
| `int(name, default, sensitive, validation)` | `intOr(name, default, sensitive, validation)` |
| `long(name, default, sensitive, validation)` | `longOr(name, default, sensitive, validation)` |
| `double(name, default, sensitive, validation)` | `doubleOr(name, default, sensitive, validation)` |
| `float(name, default, sensitive, validation)` | `floatOr(name, default, sensitive, validation)` |
| `uuid(name, default, sensitive, validation)` | `uuidOr(name, default, sensitive, validation)` |
| `duration(name, default, sensitive, validation)` | `durationOr(name, default, sensitive, validation)` |
| `enum(name, default, sensitive, validation)` | `enumOr(name, default, sensitive, validation)` |
| `boolean(name, default, sensitive, validation)` | `booleanOr(name, default, validation)` |
| `boolean(name, sensitive, validation)`, `optionalBoolean(name, sensitive, validation)` | `boolean(name, validation)`, `optionalBoolean(name, validation)` |
| Delegate `string(default, sensitive, validation)` | `stringOr(default, sensitive, validation)` |
| Delegate `int(default, validation)`, and `long`, `double`, `float`, `uuid`, `duration`, `enum` alike | `intOr(default, sensitive, validation)`, and `longOr`, `doubleOr`, `floatOr`, `uuidOr`, `durationOr`, `enumOr` alike |
| Delegate `boolean(default, validation)` | `booleanOr(default, validation)` |
| Delegate `int(validation)`, `optionalInt(validation)`, and `long`, `double`, `float`, `uuid`, `duration`, `enum` alike, with their `optionalXxx` | `int(sensitive, validation)`, `optionalInt(sensitive, validation)`, and so on. A trailing lambda compiles unchanged; pass `validation` by name when it is not trailing. |

Behaviour changes:

- The typed delegates of `int`, `long`, `double`, `float`, `uuid`, `duration` and `enum`, in all
  three forms, take `sensitive`. A sensitive value that fails conversion or validation stays out of
  the exception message, its `rawValue` and its cause, as it already did for the direct reads.
- `env.int("PORT", 5432)` and `env.int("PORT", default = 5432)` no longer compile; write
  `env.intOr("PORT", 5432)`. `env.boolean("DEBUG", false)` no longer compiles either; write
  `env.booleanOr("DEBUG", false)`.
- Passing `sensitive` to a boolean read or delegate no longer compiles.

### Listeners and commands

In the enable phase, surf-api registers the listener and command beans of a plugin context, before
the `onEnable` hooks run, and unregisters the listeners when the plugin is disabled:

- Paper: beans implementing `Listener`
- Velocity: beans with `@Subscribe` methods
- Minestom: beans of type `EventNode`, attached to the plugin's event node, and beans implementing
  `EventRegistrar`, which register on a child node of it
- every platform: beans with `@SurfEventHandler` methods
- commands: beans extending `CommandAPICommand` or `CommandTree`, and `CommandRegistrar` beans that
  call the command DSL in `register()`

```kotlin
@Service
class ShopService {
    suspend fun open(player: Player) {}
}

@Component
class ShopCommands(private val shop: ShopService) : CommandRegistrar {
    override fun register() {
        commandAPICommand("shop") {
            playerExecutorSuspend { player, _ -> shop.open(player) }
        }
    }
}
```

Remove your own registration calls for these beans; otherwise surf-api registers them a second
time.

On every platform, surf-api unregisters a plugin's `@SurfEventHandler` beans before its `onDisable`
hooks run, and when its enable fails. An event fired from then on, also by a hook, does not reach
them. A failure to unregister is logged and does not stop the hooks. In the standalone runtime the
beans are those of the root context, and `shutdown` unregisters them before the hooks.

On Minestom, surf-api calls `register` of an `EventRegistrar` bean with a child node of the plugin's
event node, named after the bean. The node and its listeners are removed when the plugin is
disabled. `@ManualListenerRegistration` on the class of an `EventNode` or `EventRegistrar` bean, or
on the `@Bean` method that declares it, leaves the bean to you, as it does for a Paper or Velocity
listener bean. A bean with `@SurfEventHandler` methods is registered either way.

On Minestom, entity selectors in commands need a permission. `PlayerArgument`, `PlayersArgument`,
`EntityArgument` and `EntitiesArgument` accepted `@` selectors from every sender, so any player
could target `@a` or probe other players with `@p[distance=..]`. Now a `Player` needs
`surf.command.selector` to write a selector; without it the command fails with
`Selector not allowed` and tab completion offers no selectors. Player names and UUIDs need no
permission, and the console, the server sender and other non-player senders are not checked. Grant
`surf.command.selector` to the groups that used selectors before; with no `PermissionProvider`
installed, players hold no permissions, so no player can use selectors.

The `tag=` option of Minestom entity selectors is rejected. It read a private entity tag that
nothing wrote, so `@e[tag=!x]` matched every entity and `@e[tag=x]` matched none. A selector with
`tag=` now fails to parse with `Option 'tag' is unsupported`; select by `name`, `type`, `team` or
your own predicate in the executor instead.

On Velocity the listener beans are registered while Velocity fires `ProxyInitializeEvent`, so their
handlers for that event never run. A bean that has to act once the proxy is up overrides
`SurfLifecycle.onEnable`.

surf-api enables the surf plugins in a `ProxyInitializeEvent` handler that runs right after the
`PostOrder.FIRST` handlers and disables them in a `ProxyShutdownEvent` handler that runs right
before the `PostOrder.LAST` ones. LuckPerms enables in its `FIRST` handler and shuts down in its
`LAST` handler, so `onEnable` and `onDisable` hooks can use it. Before, surf-api's handlers ran
before and after every other handler, and a hook that called LuckPerms failed. A
`ProxyInitializeEvent` handler at `PostOrder.FIRST` no longer finds its beans enabled, and a
`ProxyShutdownEvent` handler at `PostOrder.LAST` no longer finds them at all; use any other order.

A failure in the enable handler shuts the proxy down before it binds its port, so it does not open
for players with plugins loaded but not enabled. The process exits with status 0. A plugin whose
own enable fails is still disabled and closed, and the others continue.

### Custom arguments

`CustomArgumentInfo` has the meaning of CommandAPI's on all three platforms: `input` is the raw
text the base argument consumed, `currentInput` is the value the base argument parsed from it.
Paper uses CommandAPI's own class. Minestom and Velocity differed.

- **Minestom, field rename.** `CustomArgumentInfo<B>(sender, input, currentInput)` replaces
  `(sender, currentInput, baseValue)`. The old `currentInput` (the raw `String`) is now `input`, and
  the old `baseValue` is now `currentInput`. `currentInput` exists before and after, so a parser
  that reads it as text keeps compiling when `B` is `String` and silently gets the parsed value.
  Rename in this order: `info.currentInput` to `info.input`, then `info.baseValue` to
  `info.currentInput`. The class is no longer a `data` class and its constructor is internal, so
  `copy`, `component1()` to `component3()`, `equals`, `hashCode` and `toString` are gone, and so are
  the public constructor and `getBaseValue()`.
- **Minestom, parameter order.** `CustomArgument(base, formatter, parser)` is the only public
  constructor; `formatter` defaults to `toString()` and the parser comes last, so a trailing
  lambda binds to the parser. `CustomArgument(base, parser)` with a positional parser value no
  longer compiles; name it (`parser = …`) or pass a trailing lambda. The two-parameter JVM
  constructor `CustomArgument(Argument, Function1)` is gone. `map(formatter, mapper)` is added
  next to `map(mapper)`; a trailing lambda binds to the mapper in both.
- **Minestom, suspending parsers.** `SuspendCustomArgument(base, scope, parser)` in
  `dev.slne.surf.api.minestom.command.args` parses with a suspending lambda and yields a
  `Deferred<T>`; a suspending executor awaits it.
- **Velocity, accessors.** `SuspendCustomArgument.CustomArgumentInfo` is a plain class instead of a
  `@JvmRecord` data class. Kotlin code reads `info.sender`, `info.previousArgs`, `info.input` and
  `info.currentInput` as before. The JVM accessors change from `input()` to `getInput()`, and
  likewise `sender()`, `previousArgs()` and `currentInput()`; the record's `copy`, `component1()`
  to `component4()`, `equals`, `hashCode` and `toString` are gone.
- **Velocity, `MiniMessageArgument`.** It takes `greedy`, and `miniMessageArgument` takes `greedy`
  and exists on `CommandTree` as well as on `CommandAPICommand`. The one-parameter JVM
  constructor and the `miniMessageArgument` function without `greedy` are replaced by the forms
  with it; source that omits `greedy` compiles unchanged. CommandAPI does not treat a greedy
  `MiniMessageArgument` as greedy, so it does not check that the argument is last.
- **`MiniMessageArgument` takes a `parser` (Paper, Velocity, Minestom).**
  `MiniMessageArgument(nodeName, greedy, parser)` and
  `miniMessageArgument(nodeName, optional, greedy, parser) { }` parse with the `MiniMessage` you
  pass. The default is surf-api's full `miniMessage`, so a call that omits `parser` behaves as
  before, and it still resolves `<click>` and `<hover>` in what a player types. For text players
  write, pass `parser = stylingOnlyMiniMessage` (`dev.slne.surf.api.messages.minimessage`): it
  resolves colour, decoration, shadow colour, `<gradient>`, `<rainbow>`, `<transition>`, `<pride>`
  and `<reset>` tags, the Surf colour tags and `<small>`, and leaves every other tag, `<click>`
  and `<hover>` included, as literal text rather than a parse error. `parser` sits before
  the trailing `block`, so a call that passes `block` as a positional argument no longer compiles;
  a trailing lambda is unchanged. The ABI dumps of `surf-api-paper-api`, `surf-api-velocity-api`
  and `surf-api-minestom-api` lose the `(String, boolean)` constructor of `MiniMessageArgument`
  with its `DefaultConstructorMarker` synthetic, and the `miniMessageArgument` functions that take
  no `MiniMessage` (two on Paper and Velocity, three on Minestom) with their `$default` synthetics;
  the versions with `MiniMessage` replace them.
  `surf-api-messages-api` gains `SurfMiniMessageHolder.stylingOnlyMiniMessage()` and the
  `stylingOnlyMiniMessage` property.

### Minestom command DSL

- **Description builders.** `withShortDescription`, `withFullDescription`, `withUsage` and
  `withHelp` are removed from `CommandAPICommand` and `CommandTree`, together with the internal
  `CommandMetadata`. Minestom stored the text and nothing read it. Delete the calls.
- **`subcommand(name) { }` attaches.** It is an extension of `CommandAPICommand` that adds the
  subcommand to the receiver and returns `Unit`. Inside a command block it used to build a
  subcommand and discard it. `withSubcommand(subcommand(…))` no longer compiles; rewrite it in one
  of two ways:

  ```kotlin
  // before: in a command block
  withSubcommand(subcommand("reload") { anyExecutor { _, _ -> reload() } })

  // after: drop withSubcommand
  subcommand("reload") { anyExecutor { _, _ -> reload() } }

  // before: a subcommand built apart from its parent
  fun reloadCommand(): CommandAPICommand {
      return subcommand("reload") { anyExecutor { _, _ -> reload() } }
  }

  // after: construct it yourself and keep withSubcommand
  fun reloadCommand(): CommandAPICommand {
      return CommandAPICommand("reload").anyExecutor { _, _ -> reload() }
  }
  ```

  A `subcommand` call outside a `commandAPICommand { }` or `subcommand { }` block, in a
  `commandTree { }` block for example, no longer resolves, because the extension needs a
  `CommandAPICommand` receiver. A `subcommand` call inside a subcommand block attaches to that
  subcommand.
- **Suggestion providers.** `replaceSuggestions`, `includeSuggestions`, `replaceSafeSuggestions` and
  `includeSafeSuggestions` with a `(SuggestionInfo) -> Collection<…>` parameter are removed. A
  lambda literal always resolved to the member that takes `ArgumentSuggestions` or
  `SafeSuggestions`, so only a value typed as that function could reach them. Pass the factory:
  `replaceSuggestions(ArgumentSuggestions.strings { info -> … })` and
  `replaceSafeSuggestions(SafeSuggestions.suggest { info -> … })`, likewise for `include`, or use
  the `…Async` extension.
- **Merged arguments share one suggestion provider.** Sibling paths whose arguments have the same
  name merge into one node, and the node keeps the first argument's suggestions. Registration now
  throws `CommandValidationException` ("declares conflicting suggestions") when the merged
  arguments carry different providers, instead of dropping the later one. Pass the same
  `ArgumentSuggestions` instance to every merged argument.
- **Position arguments.** `locationArgument` is `positionArgument` and `location2DArgument` is
  `position2DArgument`, on `CommandAPICommand`, `CommandTree` and `Argument<T>`. The value is a
  `Vec`, not a `Location`. Parameters and blocks are unchanged.

The ABI dump of `surf-api-minestom-api` loses the eight description builders, `locationArgument`
and `location2DArgument` on three receivers with their `$default` bridges, the receiver-less
`subcommand(String, Function1)` with its `$default`, and the four provider overloads; it gains
`positionArgument`, `position2DArgument` and `CommandAPICommand.subcommand`, which returns `void`.

### `refreshCommands()` on a surf Minestom server sends on the next tick

`Player.refreshCommands()` of a `SurfMinestomPlayer` used to send the command tree at once, on every
call. It now sends it on the player's next tick, once for calls that arrive until then. A player who
is in no instance yet still gets it at once. Code that reads the packet right after the call has to
wait for a tick.

### Bukkit listener helpers

`listen<T> { }` was an extension on `Any` that registered under the plugin which provided the
receiver's class, so a call from surf-api's own classes registered under surf-api. It is now an
extension on `Plugin` and registers under that plugin:

```kotlin
// before
listen<PlayerJoinEvent> { player.sendMessage("Welcome") }

// after
plugin.listen<PlayerJoinEvent> { player.sendMessage("Welcome") }
```

The argument-less `SingleListener.register()` was removed for the same reason. A call such as
`plugin.listen<T>(register = false) { }.register()` still compiles, because it now resolves to
`Listener.register()`, which calls `registerEvents` and registers no handler for a `SingleListener`.
Search for every such call and replace it with `listener.register(plugin, PlayerJoinEvent::class)`,
or with `plugin.listen<PlayerJoinEvent> { }`. The same holds for `singleListener.register(plugin)`.

A `SingleListener` bean was registered through `registerEvents`, which finds no `@EventHandler`
method on it, so it never fired. surf-api now registers the bean with `registerEvent` for the event
class named by its type argument; the subclass has to state that argument:

```kotlin
@Component
class JoinGreeter : SingleListener<PlayerJoinEvent>() {
    override fun PlayerJoinEvent.onEvent() {
        player.sendMessage("Welcome")
    }
}
```

### Placeholders for PlaceholderAPI and MiniPlaceholders

The Paper placeholder API no longer belongs to PlaceholderAPI. It lives in
`dev.slne.surf.api.paper.placeholder`, a placeholder returns an Adventure `Component?`, and surf-api
registers it with every supported placeholder plugin that is installed: PlaceholderAPI and
MiniPlaceholders 3.0 or later. surf-api declares MiniPlaceholders as a new soft dependency and
ignores an older version of it.

A class annotated with `@PlaceholderExpansion` is a component that surf-api registers in the
plugin's enable phase and unregisters on disable. Its `@Placeholder` methods replace
`PapiPlaceholder` subclasses, and `PlaceholderExpansionFallback` replaces `parseWithNoParams`.

Before:

```kotlin
class CoinsPlaceholder : PapiPlaceholder("coins") {
    override fun parse(player: OfflinePlayer, args: List<String>) = coins(player).toString()
}

@Service
class CoinsExpansion(private val papiHook: SurfPaperPAPIHook) : SurfLifecycle {
    private val expansion = PapiExpansion("example", listOf(CoinsPlaceholder()))

    override suspend fun onEnable() = papiHook.register(expansion)
    override suspend fun onDisable() = papiHook.unregister(expansion)
}
```

After:

```kotlin
@PlaceholderExpansion("example")
class CoinsExpansion(private val coins: CoinService) {

    @Placeholder("coins")
    fun coins(player: OfflinePlayer?): Component? = player?.let { coins.balanceText(it) }
}
```

A `@Placeholder` method takes `OfflinePlayer?`, `OfflinePlayer` or `Player`, optionally followed by
the arguments as one `String`, and returns `Component?`. A non-null `OfflinePlayer` skips requests
without a player, and `Player` skips players that are offline; both leave those unresolved. The
author and version default to the plugin's. A class listed in `placeholders` is used as its Kotlin
`object`, as its bean in the plugin's context, or created through the context and destroyed on
disable; several matching beans fail the plugin's enable.

The two placeholder plugins differ:

| | PlaceholderAPI | MiniPlaceholders |
| --- | --- | --- |
| Request | `%example_coins_a_b%` | `<example_coins:a:b>` |
| Returned `Component` | legacy section-sign text: colors and decorations stay; hover and click events, fonts and insertions are lost | unchanged |
| Players | any `OfflinePlayer`, or none | online players, or none |
| `PlaceholderExpansionFallback`, `%example_%` | yes | no |

These names changed, with their packages under `dev.slne.surf.api`:

| 3.x | 4.0 |
| --- | --- |
| `paper.hook.papi.expansion.PapiExpansion` | `paper.placeholder.ManualPlaceholderExpansion` |
| `paper.hook.papi.expansion.PapiPlaceholder` | `paper.placeholder.ManualPlaceholder` |
| `paper.hook.papi.SurfPaperPAPIHook` | `paper.placeholder.SurfPlaceholderHook` |
| `PapiPlaceholder.parse` and `PapiExpansion.parseWithNoParams` return `String?` | they return `Component?` |

Earlier 4.0 builds had `ManualPapiExpansion`, `SurfPaperPapiHook` and, in `paper.hook.papi`,
`@PapiExpansion`, `PapiExpansionFallback` and `@Placeholder`. `@PapiExpansion` is now
`@PlaceholderExpansion` and no longer requires PlaceholderAPI, so the annotated class must not
reference a placeholder plugin's types. `PapiExpansionFallback` is now
`PlaceholderExpansionFallback`, its `onRequest` returns `Component?`, and `@Placeholder` methods no
longer return `String?`. `SurfPlaceholderHook` has no `Companion` and no `instance`; inject the hook
as a bean.

The hand-built `ManualPlaceholderExpansion` class and `SurfPlaceholderHook` still work, with these
changes:

- `%identifier_%` now reaches `parseWithNoParams`; before, it never did.
- A request without a player stays unresolved; before, it threw.
- Identifiers and placeholder names consist of ASCII letters, digits and `-`, and match ignoring
  case. 3.x rejected only `%`, `{` and `_`, so rename a placeholder such as `top.balance`.
- Identifiers are unique ignoring case, and so are the placeholder names of one expansion: the
  constructor throws `IllegalArgumentException` for two names that are equal ignoring case. Before,
  the later placeholder of a duplicate name replaced the earlier one.
- `register` throws `IllegalStateException` when a placeholder plugin rejects the expansion; before,
  the rejection was ignored.
- `unregister` removes only the instance that was registered, not any expansion with the same
  identifier.

## 18. The legacy scoreboard API was removed

The package `dev.slne.surf.api.paper.scoreboard` is gone: `SurfScoreboardApi`, `SurfScoreboard`,
`SurfScoreboardBuilder`, `SurfAutoUpdatableScoreboard`, `SurfAutoUpdatablePlayerScoreboard` and the
helpers of `scoreboard-extensions.kt`. It had been deprecated since 3.46.0. Use the sidebar API in
`dev.slne.surf.api.paper.sidebar`.

surf-api no longer depends on `net.megavex:scoreboard-library`. `surf-api-paper` exported
`scoreboard-library-api`, so a plugin that used `net.megavex` classes through surf-api has to
declare the library itself.

Pass your own plugin to the sidebar functions. A sidebar is active once its plugin is enabled, so
you can create it earlier, even in a bean property. A sidebar closes when its plugin is
disabled. A player sees the sidebar shown last; closing it or removing the viewer shows the one
below it again.

| 3.x | 4.0 |
|---|---|
| `SurfScoreboardBuilder.builder(title)` … `build()` / `enable()` | `sidebar(plugin) { title(title) … }`, returns `SurfViewerSidebar` |
| `buildAutoUpdatable()` | `autoUpdatingSidebar(plugin) { updateInterval = … }`, returns `SurfAutoUpdatingSidebar`. The interval is configurable; the old one was 5 ticks. |
| `buildAutoUpdatablePlayer()` | `globalSidebar(plugin) { … }`, returns `SurfGlobalSidebar` |
| `addLine(text)` | `line(text)` |
| `addUpdatableLine(supplier)` | `sharedLine { … }` |
| `addViewerLine(function)` | `line { viewer -> … }` |
| `addViewerComponent(function)` | `buildViewerLines { viewer -> … }` |
| `addAnimatedLine(frames)` | `animatedLine(frames)` |
| `addGradientLine(text, start, end)` | `gradientLine(text, start, end)` |
| `addLineSeparator()` | `separator()` |
| `disable()` | `close()`; a closed sidebar cannot be enabled again |
| `buildSidebarComponent { }` | `buildViewerLines { viewer -> buildLine { … } }` |
| `buildStaticLine { }`, `buildDynamicLine { }` | `buildLine { … }` |
| `buildStaticLine(ScoreFormat.fixed(x)) { }` | `buildLine(score = x) { … }` |

What the sidebar API does not cover:

- There is no `scoreboardLibrary()` replacement for custom teams and objectives, and no custom
  `SidebarAnimation`.
- A score is a fixed `Component`; other `ScoreFormat` values are not supported.
- Viewer lines render on a background dispatcher, not on the viewer's entity thread. A line that
  reads entity or world state switches with `withContext(dispatchers.entity(viewer))`.

## 19. Dependencies and published jars

**DataFixerUpper.** surf-api no longer depends on `com.mojang:datafixerupper`: `surf-api-core-api`,
`surf-api-nbt-api` and `surf-api-serialization-api` do not export it, and the surf Gradle plugins do
not relocate `com.mojang.serialization` or `com.mojang.datafixers`. On Paper, a plugin's DFU
references bind to the server's own `com.mojang.serialization`. A plugin that used DFU through
surf-api declares it itself. The DFU-based API is removed without replacement:

- `dev.slne.surf.api.nbt.serializer.NbtOps`
- the `Codec` extensions in `dev.slne.surf.api.serialization` (`codec-extensions.kt`):
  `Codec.xor`, `fixedSize`, `Codec.ranged`, `Codec.positive`, `positiveInt`, `positiveLong`,
  `positiveDouble`, `positiveFloat`, `positiveShort`, `positiveByte`, the `component1` and
  `component2` operators of DFU's `Pair`, and `toDataFixerPair`
- the codec holders `LocalTimeCodec`, `ZoneIdCodec` and `ZoneOffsetCodec`. The kotlinx
  serializers `LocalTimeSerializer`, `ZoneIdSerializer` (formerly `ZonedIdSerializer`, see
  section 20) and `ZoneOffsetSerializer` stay.

**Reactor Netty and Netty.** `surf-api-core-api` does not export `reactor-netty-core`,
`reactor-netty-http` or `io.netty`. A plugin that used them through surf-api declares them; on Paper
and Velocity, compile against the server's Netty with `compileOnly`. On Minestom and standalone,
`surf-api-minestom-impl` and `surf-api-standalone-impl` ship only `netty-buffer` and `netty-common` at
runtime; code that needs another Netty module, such as transport, handler or codec, brings it
itself.

**PacketEvents.** `surf-api-common-api` does not export `packetevents-api`. `surf-api-core-api` and
every aggregate coordinate still export it. A project that depends on `surf-api-common-api`,
`surf-api-command-api`, `surf-api-command-upstream`, `surf-api-config-api`,
`surf-api-inventory-api`, `surf-api-luckperms-api`, `surf-api-messages-api` or
`surf-api-reflection-api` without `surf-api-core-api` loses PacketEvents on its compile classpath
and declares `packetevents-api` itself if it uses it.

**Ktor and OkHttp.** `surf-api-core-api` does not export the Ktor client (`ktor-client-core`,
`ktor-client-okhttp`, content negotiation, `ktor-serialization-kotlinx-json`) or OkHttp, and the
platform modules no longer ship OkHttp at runtime. A plugin that used either through surf-api
declares and bundles it itself, or uses the JDK's `java.net.http.HttpClient`.

**Guava, Gson and SLF4J on Paper.** The surf-api Paper plugin does not bundle Guava, Gson or
`slf4j-api`. Plugins that reach them through surf-api's joined class path get the Paper server's
versions.

**BouncyCastle relocation.** The surf-api Paper and Velocity plugins relocate
BouncyCastle, which jnats uses for NKey authentication, together with `io.nats` to
`dev.slne.surf.nats.libs`, and leave out BouncyCastle's native `libbc` libraries. BouncyCastle then
runs its Java implementation. Code that used `org.bouncycastle` classes through a surf-nats jar
declares BouncyCastle itself. On Minestom, `io.nats` and BouncyCastle stay unrelocated.

**No `-all` variants.** The surf-api modules built on surf-api's own conventions (every api, impl and
aggregate module outside `infra/`) do not publish a `shadowRuntimeElements` variant, so no
coordinate such as `dev.slne.surf.api:surf-api-core-api:4.0.0:all` exists. Depend on the plain
artifact instead of the `all` classifier or `Bundling.SHADOWED`. The shaded runtime jars of
`surf-api-paper-impl`, `surf-api-velocity-impl` and `surf-api-standalone-impl` are attached to the
GitHub release; their plain artifacts stay in the Maven repository. The `shadow` publications of
the `infra/` libraries, such as the `-all` jars of `surf-api-redis-api` and
`surf-api-redis-spring`, are unchanged.

**Velocity proxies run Velocity-CTD.** surf-api requires Velocity-CTD. On the original Velocity, or
on any build without the virtual plugin `velocityctd`, surf-api logs one error that names the build
and shuts the proxy down before the proxy opens its port, so no surf plugin starts. Move such a
proxy to Velocity-CTD before you update.
[platform/velocity/VELOCITY-CTD.md](platform/velocity/VELOCITY-CTD.md) lists what surf-api uses of
Velocity-CTD.

**Third-party libraries are compile-only.** The api modules, and with them `surf-api-core`,
`surf-api-paper`, `surf-api-velocity` and `surf-api-minestom`, declare the Kotlin stdlib,
kotlin-reflect, kotlinx-coroutines, kotlinx-serialization, Adventure, Adventure NBT, Configurate,
Spring, glm, aedile, inventory-framework, the CommandAPI Kotlin DSLs, wyck and the utility
libraries (Guava, dazzleconf, the Commons libraries, flogger, spongepowered math) as
`compileOnlyApi`. A plugin still compiles against them, but they no longer reach its runtime
classpath: the surf-api runtime on the server ships them.

- A test that runs plugin code without a server would lose these libraries at runtime. The surf
  Gradle plugins add them to `testRuntimeOnly`: `surf-api-standalone` for
  `dev.slne.surf.api.gradle.core` projects, and for Paper, Velocity and Minestom plugin projects the
  libraries the platform's surf-api runtime ships, minus those its server API already brings. Delete
  `testRuntimeOnly` lines that only declared such libraries. Velocity plugin tests also get
  `velocity-api` on `testImplementation`, as Paper plugin tests get `paper-api`.
- Only Gradle builds can consume surf-api. `compileOnlyApi` exists only in Gradle module metadata;
  the Maven POMs leave these libraries out, so a Maven build cannot compile against surf-api.
- `surf-api-standalone` and `surf-api-minestom-server` keep shipping everything at runtime.
- `kotlinx-coroutines-reactor`, `kotlinx-coroutines-reactive` and `reactor-core` left the api
  modules' compile classpath as well. `surf-api-redis-api`, whose types extend Reactor's, declares
  them itself; other code that uses them declares them with `compileOnly`. The surf-api runtime
  still ships them.

**Exposed and r2dbc-spi are dependencies.** The `surf-api-database-r2dbc` jar no longer bundles
Exposed or `io.r2dbc:r2dbc-spi`; it declares both as dependencies, under their own packages, and
Exposed brings `kotlinx-datetime`. The PostgreSQL R2DBC driver stays bundled but keeps its own
package `io.r2dbc.postgresql`, because Exposed refers to its JSON codec. The R2DBC pool, the
MariaDB driver, the JDBC drivers, Netty and Flyway stay bundled and relocated below
`dev.slne.surf.database.libs`. Rewrite the imports:

```kotlin
// before
import dev.slne.surf.database.libs.org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import dev.slne.surf.database.libs.io.r2dbc.spi.IsolationLevel
// after
import org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase
import io.r2dbc.spi.IsolationLevel
```

`MicroserviceReliabilityAutoConfiguration.atomicOperations` takes the unrelocated
`org.jetbrains.exposed.v1.r2dbc.R2dbcDatabase`. A project that declares Exposed or `r2dbc-spi`
itself shares the library's copy; Gradle picks one version. Do not add
`org.postgresql:r2dbc-postgresql`: the bundled copy conflicts with a second one.

A service that keeps `READ UNCOMMITTED` imports `io.r2dbc.spi.IsolationLevel` for its
`SurfDatabaseConfigurer`. Section 14 lists the database defaults that change in 4.0 and the steps
for an existing database.

**kotlinx-serialization-protobuf 1.11.0.** The surf-api runtime ships
`kotlinx-serialization-protobuf` 1.11.0, next to core, JSON and CBOR 1.12.0. 1.12.0 and 1.13.0
allocate serial descriptors for every field of every message, which made each surf-nats message
several times slower. The wire format of surf-nats messages is unchanged.

- `ProtoUnknownFieldHolder`, which 1.12.0 added, does not exist in 1.11.0.
- 1.11.0 leaves out the property of a `@ProtoOneOf` case class when it holds its default value, so
  the reader does not learn which case was set. In a hand-written message, declare that property
  without a default value, or annotate it with `@EncodeDefault`. The classes that the surf-nats
  generator writes declare none.
- `ProtoBufSchemaGenerator` describes inline value classes as it did before 1.12.0.
- The surf Gradle plugins resolve every request for the library to 1.11.0, including a version that
  your own build declares. A project without a surf Gradle plugin imports `surf-api-bom`, which
  constrains the version; without either, Gradle raises the library to the version of the other
  serialization modules.

**Configurate comes from GeyserMC's fork.** surf-api no longer builds against
`dev.slne.forks.configurate:*:1.0.0`. The three modules now come from
[GeyserMC/Configurate](https://github.com/GeyserMC/Configurate) at 4.3.0, served by
`https://repo.opencollab.dev/maven-releases/`:

| Before | After |
|---|---|
| `dev.slne.forks.configurate:configurate-yaml:1.0.0` | `org.geysermc.configurate:configurate-yaml:4.3.0` |
| `dev.slne.forks.configurate:configurate-jackson:1.0.0` | `org.geysermc.configurate:configurate-jackson:4.3.0` |
| `dev.slne.forks.configurate:configurate-extra-kotlin:1.0.0` | `org.geysermc.configurate:configurate-extra-kotlin:4.3.0` |

- A build that declared the old coordinates itself replaces them and declares the repository with a
  content filter for `org.geysermc.configurate`; `geyserConfigurate()` in
  `dev.slne.surf.api.gradle.util` does that. A build that only compiles against surf-api needs the
  repository too, because the config modules expose the Configurate modules to it.
- The core, Jackson and Kotlin packages keep `org.spongepowered.configurate`, so
  `@ConfigSerializable`, `@Comment` and the node API do not change. The YAML loader moved: replace
  the imports of `org.spongepowered.configurate.yaml.YamlConfigurationLoader` and `NodeStyle` with
  `org.geysermc.configurate.yaml.YamlConfigurationLoader` and `NodeStyle`.
- The surf Gradle plugins relocate `org.geysermc.configurate` to
  `dev.slne.surf.api.libs.configurate`, next to the existing `org.spongepowered.configurate` rule.
  A hand-written `relocate` rule for Configurate needs the second package as well.
- The fork's core, Jackson and Kotlin artifacts declare the capability
  `org.spongepowered:configurate-*`. A classpath that also carries the upstream modules, as a Paper
  dev bundle does, fails with a capability conflict. The surf Gradle plugins select the fork in
  every configuration; a build without them does the same with
  `resolutionStrategy.capabilitiesResolution.withCapability("org.spongepowered:configurate-core")`
  and the same call for `configurate-jackson` and `configurate-extra-kotlin`.

**Minestom comes from the 26.3 release.** surf-api builds against `net.minestom:minestom` and
`net.minestom:testing` at `2026.12.07b-26.3`, served by Maven Central, instead of the moving
`26_3-SNAPSHOT`. The surf Minestom Gradle plugins add the same `testing` version to a project's
test classpath, and the `minestom-server` plugin adds the same `minestom` version.

- A project needs no Minestom snapshot repository any more. Delete the Sonatype snapshot
  repository `https://central.sonatype.com/repository/maven-snapshots/` from the build unless
  another dependency still needs it.
- A project that pins its own Minestom version moves to a 26.3 release to match surf-api. surf-api
  targets Minecraft 26.3 only, so a Minestom 26.4 build is not supported.

**The Minestom and microservice consoles run on PaperMC's pearl.** surf-api dropped
`net.minecrell:terminalconsoleappender` and its version catalog entry, and `withConsole()` and the
microservice console use `PearlConsole` from `io.papermc.pearl:pearl-console` and
`pearl-console-log4j` at 0.0.2. `withConsole()` and `ConsoleFeatureBuilder` keep their signatures.
The behaviour changes as follows:

- A server or service that ships its own `log4j2.xml` renames the appender and the converters:

  | Before | After |
  |---|---|
  | `<TerminalConsole>` | `<PearlConsole>` |
  | `<LoggerNamePatternSelector>` | `<PearlLoggerNamePatternSelector>` |
  | `%highlightError{...}` | `%pearlHighlight{...}` |
  | `%minecraftFormatting` | `%pearlLegacyMinecraftFormatting` |
  | `%stripAnsi{...}` | `%pearlStripAnsi{...}` |

  A file appender that wrote ANSI codes now uses `%pearlStripAnsi{%msg}`. The configuration keeps
  `shutdownHook="disable"`; the generated `log4j2.xml` of the Minestom server plugin and the one of
  the microservice runtime already follow this.
- The system properties `terminal.jline` (`false` turns the terminal off) and
  `terminal.keepMinecraftFormatting` are unchanged, and `terminal.ansi=false` still turns colours
  off. `terminal.ansi=true` is replaced by `net.kyori.ansi.colorLevel`.
- Without a terminal, such as a hosting panel, the console reads and writes plain lines. The end of
  that input does not ask the server to stop. New: `Ctrl+D` on an empty line of a terminal asks the
  server to stop, as `Ctrl+C` already did, and the line `stop` stops a Minestom server that
  registers no command of that name.
- A custom entry point calls `ConsoleShutdown.disableDefaultHooks()` before logging starts, and
  `ConsoleShutdown.shutdown()` once the server has stopped. The Minestom server plugin registers a
  delegate agent for the first call and the runtime's shutdown hook makes the second one; the
  microservice runtime does both in `runMicroservice`.
- JLine's `jline-terminal-ffm` provider needs native access. The Minestom server plugin and the
  microservice plugin write `Enable-Native-Access: ALL-UNNAMED` into the manifest of the server or
  service jar. A launch that does not go through that jar passes
  `--enable-native-access=ALL-UNNAMED`, or accepts the JVM's warning.
- pearl is published on `https://repo.papermc.io/repository/maven-public/`, not on Maven Central.
  A project that builds a server or a service declares that repository with a content filter for
  `io.papermc.pearl`. The Minestom server downloads pearl from the repositories of the project.
- The microservice console completes commands and their arguments and keeps a history on a terminal.

**Relocation helpers of the Gradle plugin.** `CommonSurfPlugin.addRelocationsForDependency` is
removed without replacement; add relocations on the `shadowJar` task. The plugins' shadow jar tasks
no longer apply a `dev.slne.surf.redis` relocation for a project dependency.

## 20. Other removed API

| Removed | Replacement |
|---|---|
| `requiredService<T>()` | Constructor injection (section 8) |
| `SurfMinestomPlugin.onLoad`, `onEnable`, `onDisable` | `SurfLifecycle` beans (section 15) |
| Minestom `PluginMeta` and `PluginDependency` as `@Serializable` data classes: the public constructors, `copy`, `componentN()`, `equals`, `hashCode`, `toString` and `serializer()`; `PluginMeta.FILE_NAME`, `CLASSPATH_INDEX`, `CLASSPATH_DIRECTORY` and `ID_REGEX` | Read `plugin.meta.id`, `name`, `version`, `dependencies` and the other properties as before; they are plain read-only properties now. The constructors and the loader constants are `@InternalSurfApi`, and a private class in `surf-api-minestom-plugins-impl` reads `minestom-plugin.json`, so the file layout is no longer part of the API. |
| `extractCallingPluginScopeOrThrow` | Nothing; see section 16. |
| The `object` `PlayerLookupService` and its nested `LookupResult` | `PlayerLookupService` is an interface now; inject it. `getUuid`, `getUsername` and `getCacheStats` keep their signatures. |
| `SurfTypeParameterMatcher` | Spring's `GenericTypeResolver.resolveTypeArgument(type, Generic::class.java)`, or `ResolvableType` for several type parameters; then `isInstance` on the resolved class |
| `mockBukkit` and `mockBukkitVersion` in the `testing { }` block of the surf Gradle plugins | Nothing; surf-api no longer tests against MockBukkit. Mock the few Bukkit statics a test needs with mockk (`mockkStatic(Bukkit::class)`). |
| `dev.slne.surf.api.shared.api.annotation.AnnotationUtils` (`findAnnotation`, `clearCache`) | Spring's `org.springframework.core.annotation.AnnotationUtils.findAnnotation(type, annotationType)`, which searches the same places and caches; `MergedAnnotations` when attributes or `@AliasFor` matter. |
| `IntOr.Disabled.enabled()`, `DoubleOr.Disabled.enabled()` | `isEnabled()` |
| `PacketWrapper<*>.sendPacket(player: Any)` | `PacketWrapper<*>.sendPacket(uuid)`, or `packetEvents.playerManager.sendPacket(player, packet)` for a player object you already hold. `sendPacket(uuid)` does nothing when the player is not online, on every platform; in standalone it used to throw. |
| `SurfVisualizer.visibleTo(player)` | `isVisibleTo(player)` |
| `SystemChatPacket.overlay` (`getOverlay`) | `isOverlay` (`isOverlay()`); `setOverlay` is unchanged |
| `LastSeenMessagesValidatorMirror.LastSeenTrackedEntry.pending` | `isPending`; the serialized field is renamed to `isPending` too, so data written with `pending` no longer decodes |
| Minestom `ParsedArgument.present`, `ArgumentDefinition.greedy` and the `Argument.greedy` override point | `isPresent`, `isGreedy`. Both types and the override point are internal API as well; see the next row. |
| Minestom: subclassing `Argument` directly, and the compile and executor model: the public `Argument` constructor with its `kind`, `rawType`, `stringify`, `isGreedy` and `listDelimiter` members, `ArgumentKind` with its cases, `ArgumentDefinition`, `SuggestionMode`, `ParsedArgument`, the data-class members and public constructors of the `ExecutorDefinition` cases and of `ExecutionInfo` (`copy`, `componentN()`, `equals`, `hashCode`, `toString`), `CommandExecutable.addExecutor`, and `inline` on the twelve non-suspending executor functions (`anyExecutor`, `playerExecutor`, `consoleExecutor`, `anyExecutionInfo`, `playerExecutionInfo`, `consoleExecutionInfo` and the six `…Resulting…` forms) | `Argument` is closed. Extend `CustomArgument` or `ListArgument`, which are open, or derive an argument with `map { }` or `filter { }`. `ArgumentKind`, `ArgumentDefinition`, `SuggestionMode`, `ParsedArgument` and `addExecutor` are `@InternalSurfApi`, as are the constructors of `ExecutionInfo` and of the `ExecutorDefinition` cases: register executors with `executes`, `executesPlayer`, `executesConsole` and the executor DSL. `ExecutionInfo` is a plain class that only the platform creates; read `sender`, `args` and `input`. The twelve functions are ordinary functions, so a non-local `return` inside their lambda no longer compiles; label it (`return@playerExecutor`). The ABI dump of `surf-api-minestom-api` loses `ArgumentKind` with its 40 cases, `ArgumentDefinition`, `SuggestionMode` with its five cases, `ParsedArgument`, the `Argument` constructor and its protected members, `addExecutor` on `CommandAPICommand`, `CommandTree` and `Argument`, and the generated members and public constructors of `ExecutionInfo` and of the `ExecutorDefinition` cases; `ListArgument` is no longer final. The synthetic `getKind` and `stringify` bridges of the argument classes stay in the dump under internal, module-suffixed names; no consumer calls them. |
| `NatsEventDeduplicator.firstDelivery(eventId)` and `firstDelivery()` | `isFirstDelivery(eventId)` and `isFirstDelivery()` |
| `SurfComponentBuilder` as an interface | An abstract class that only surf-api implements. Builder blocks and calls are unchanged; a class of your own that implements it no longer compiles. |
| The colour interfaces in `dev.slne.surf.api.messages.builder` and `.builder.colors` (`ComponentBuilderColor`, `ComponentBuilderColors`, `SurfComponentBuilderColors`, `MinecraftComponentBuilderColors` and the 26 `*ComponentBuilderColor` interfaces) | Plain members of `SurfComponentBuilder`: `primary(...)`, `red(...)`, `appendErrorPrefix()` and the rest. Calls inside a builder block are unchanged; delete imports of these interfaces. |
| `coloredComponent(value, color, ...)` | `colored(value, color, ...)` |
| `SurfComponentBuilder.note(any: Any, ...)` | `note(...)` with a `String`, `Boolean`, `Char` or `Number`, like the other colour members. Calls with one of these types compile unchanged; pass any other value as `note(value.toString())`. |
| `text(any: Any, color)` in `dev.slne.surf.api.messages.adventure` | The `String`, `Number`, `Boolean` and `Char` overloads stay; pass any other value as `text(value.toString())`. Inside a `buildText` block the call created a component and discarded it; `text(...)` there is the builder member, which appends. |
| `String.withKey(value)`, `String.defines(value)`, `String.named(value)` and the three `Namespaced` variants | `key(namespace, value)`, or `namespaced.toKey(value)` for a `Namespaced`. All six did what `Key.key(namespace, value)` does. |
| `@NoLowercase` and the `@NoLowercase String` parameter of `appendDisconnectMessage` and `CommonComponents.renderDisconnectMessage` | Nothing; the parameter is a plain `String`. The annotation's pattern was never checked, and the headline is upper-cased anyway. |
| `DefaultFontInfo.RIGHT_PERENTHESIS` | `DefaultFontInfo.RIGHT_PARENTHESIS` |
| The extension `ComponentBuilder.appendNewline(amount)` returned `Unit` | It returns the builder (`B`), so calls chain like `appendNewline()`; an `amount` of 0 appends nothing and still returns the builder. `SurfComponentBuilder.appendNewline(amount)` already did. |
| `SurfComponentBuilder.translatable(key)` coloured the component white by default | The `color` parameter defaults to `null`, so the component inherits the colour of its parent, like `text(...)`. Pass `Colors.WHITE` to keep the old look. |
| `appendAsync { }`, `appendNewlineAsync { }`, `appendNewInfoPrefixedLineAsync { }` and the success, warning and error variants | `append { }`, `appendNewline { }`, `appendNewInfoPrefixedLine { }` and so on. They are `inline`, so the block may suspend. |
| `CommonComponents.renderKickDisconnectMessage` and `renderDisconnectMessage` overloads that take a builder (generic `B : TextComponent.Builder` or `SurfComponentBuilder`) | `builder.appendKickDisconnectMessage(...)` and `builder.appendDisconnectMessage(...)`, or the overloads without a builder. |
| `TextComponent.Builder` as the receiver of the `renderKickDisconnectMessage` and `renderDisconnectMessage` blocks | `SurfComponentBuilder`. A bare `text("...", color)` in such a block now appends the text; before, it created a component and discarded it. |
| Style calls (`color`, `decorate`, `clickEvent`, `hoverEvent`, `style`) on the receiver of a `renderKickDisconnectMessage` or `renderDisconnectMessage` block styled the whole message | They style only the block's own part, which is appended as a child component. Style the whole message on the returned component. `appendKickDisconnectMessage` and `appendDisconnectMessage` now write header, headline, message and footer directly into the outer builder instead of one child component, so style that builder to style the whole message. |
| Paper: `suspend fun OfflinePlayer.getLuckPermsUser()` | `OfflinePlayer.loadLuckPermsUser()`; Velocity gains `Player.loadLuckPermsUser()`. |
| File facades `UtilBukkit.getLuckPermsUser`, `getLuckPermsUserOrNull`, `getPrefixedName` (Paper) and `LuckPermsAccessKt` (the `User` and `Audience` extensions) | `UtilLuckPerms` and `LuckPermsExtensions`. Kotlin callers only recompile. The message of `Audience.getLuckPermsUser()` for a missing user changed. |
| `CompoundBinaryTag.fast(synchronize = true)`, `buildFast(synchronize = true)` | `fast(concurrent = true)`, `buildFast(concurrent = true)`. A concurrent tag is backed by a `ConcurrentHashMap` instead of a synchronized map, and `keySet()` of every tag is a read-only view. |
| `FastCompoundBinaryTag.getString(key)`, `getList(key)`, `getList(key, expectedType)` and `getCompound(key)` returned `null` for a missing key or another tag type (the `defaultValue` parameter defaulted to `null`) | They follow `CompoundBinaryTag` and return a non-null empty value: `""`, `ListBinaryTag.empty()` and `CompoundBinaryTag.empty()`. The overloads with a `defaultValue` still return it, `null` included, but the parameter has no default; pass `null` to get `null`. The synthetic `getString$default`, `getCompound$default` and both `getList$default` methods are gone with it. |
| `dev.slne.surf.api.paper.command.util.idOrThrow` (`PlayerProfile.idOrThrow()`) | `dev.slne.surf.api.paper.util.idOrThrow`; only the import changes. The facade class changed from `AsyncPlayerProfileArgumentUtilsKt` to `UtilPlayerProfile`. |
| `SurfCommandUtil.failWithMessage(...)` and `failWithBuilder(...)` returned `Unit` | They return `Nothing`, so Kotlin code after the call is unreachable and the call ends a branch. Java sees `Void` instead of `void`; a call used as a statement compiles unchanged. |
| NATS health indicator (`nats`): up with the detail `connection: none` while the context has no connection | `UNKNOWN` with the detail `connection: no client` while the context has no `NatsClient`; `DOWN` while a client exists and the connection is not `CONNECTED`, including before it connected. `microservicectl health` now reports only `DOWN` and `OUT_OF_SERVICE` as unhealthy, so a microservice that uses nothing of NATS stays healthy. |
| `SuspendPaginationClickEventProvider.getCallback` ran with the render coroutine as its `CoroutineScope` receiver, so the default page buttons failed when clicked after `render()` returned | `getCallback` takes `SuspendPaginationBuilder.clickScope`, surf-api's runtime scope by default, as its first argument. The default page buttons work after `render()` returns. Work a custom provider launches on that scope outlives the render; set `clickScope` to the plugin's scope to tie it to the plugin. |
| `SuspendPaginationRowRenderer.renderRow`, `SuspendPaginationRowRenderer.Simple.render` and the hooks of `SuspendPaginationRenderer` were `suspend fun CoroutineScope.…`, so only an object expression could implement them | Plain `suspend fun`s without the receiver; a lambda works: `rowRenderer { value, index -> … }`. Replace `override suspend fun CoroutineScope.renderRow(` with `override suspend fun renderRow(`. A suspend renderer that launched work on the receiver wraps it in its own `coroutineScope { }`. The `changePageEvent` argument of `SuspendPaginationRenderer.renderFooter` is a `suspend (Int) -> ClickEvent<*>?`. |
| `PaginationRenderer` and `SuspendPaginationRenderer` hooks took the frame values positionally: `renderEmpty()`, `renderUnknownPage(page, pages)`, `renderHeader(width, indent, title, page, pages)`, `renderRow(width, indent, page, pages, value, contentIndex, renderer)`, `renderFooter(width, indent, page, pages, firstPage, previousPage, nextPage, lastPage, changePageEvent)`, `renderPreviousPageButton(button, clickEvent, enabled)` and `renderNextPageButton(button, clickEvent, enabled)` | Every hook takes a `PaginationFrame` (`width`, `indent`, `page`, `pages`, `title`) as its first parameter and keeps the rest: `renderHeader(frame)`, `renderRow(frame, value, contentIndex, renderer)`, `renderFooter(frame, firstPage, previousPage, nextPage, lastPage, changePageEvent)`, `renderPreviousPageButton(frame, button, clickEvent, enabled)`. Read `frame.width` instead of `width`, and so on. `renderEmpty` gets `pages = 0`, `renderUnknownPage` the requested `page`. You cannot create a frame. |
| `PageButton` was a `data class` with a `String text` | A plain class `PageButton(label: Component, enabledStyle, disabledStyle)`: no `copy`, `component1` to `component3`, `equals`, `hashCode`, `toString` or `getText`. Wrap the text: `PageButton(Component.text("[<]"), …)`. The renderer merges the state style over the label's style. The `firstPageButton(text, …)`, `previousPageButton`, `nextPageButton` and `lastPageButton` builder functions still take a `String`. |
| `NmsProvider`, `NmsProvider.current`, `@NmsProviderMarker`, `NmsProviderMeta`, `NmsProviderConfig` and the twenty bridge proxies in `dev.slne.surf.api.paper.server.proxy` | Inject the bridge interface (`SurfPaperNmsItemBridge`, `SurfGlowingApi`, `TickThreadGuard`, ...). Each NMS version module contributes its implementations as beans through a configuration annotated with `@ConditionalOnMinecraftVersion`. |
| `NmsVersionResolver.current`, `NmsVersion.NEWEST` | `NmsVersionResolver.resolve(minecraftVersion)`, or inject the selected `NmsVersion` bean. |
| NMS version fallback: a server without bindings of its own version ran on the newest bindings | It runs on the newest bindings not newer than the server; a server older than every supported version fails surf-api's bootstrap. |
| Paper NMS: `suspend fun SurfPaperNmsPlayerBridge.editOfflineInventory(profile: PlayerProfile, edit: (PlayerInventoryEdit) -> Unit)`, which threw `IllegalArgumentException` for an online player | `suspend fun editInventory(profile: PlayerProfile, edit: (PlayerInventoryEdit) -> Unit)`. An online player is edited live on the player's thread: `items` holds copies of the storage slots, and the changed ones are written back; `equipment` is the live equipment. During a login the call waits until the player joined or the connection closed. Edits of one player's file run one after another, the main hand maps to the held slot as online, and the file is written under the server's current data version. |
| Paper NMS: `SurfPaperNmsEntityBridge.captureVehicleNbt(rootVehicle)` returned bytes without an entity id when the server refused to save the vehicle, and `restoreVehicle` returned `null` for them; on Minecraft 26.1 the bytes also carried no data version | It throws `IllegalArgumentException` when the server refuses to save `rootVehicle` as a root: it is a passenger, it was killed or discarded, it is not persistent (`Entity.isPersistent` is `false`) or its type cannot be serialised. Make a vehicle persistent before capturing it, or catch the exception. On 26.1 the bytes carry the running data version, so `restoreVehicle` upgrades them from the version they were captured under. |
| `byIdMap`, `byByteIdMap`, `byStringIdMap` and `byEnumMap` (facade `SurfUtil`) | The standard library: `values.associateBy { it.id }`, `enumEntries<E>().associateBy(...)`, `associateWith(...)`. |
| `setFinalField`, `setStaticFinalField` (facade `SurfUtil`) | Nothing; surf-api no longer writes `final` fields. |
| `ById`, `ById.ByByteId`, `ById.build(enumClass)`, `ByEnum`, `ToByteFunction` in `dev.slne.surf.api.common.util` | Nothing. Declare the interface in your project; replace `ById.build(E::class.java)` with `enumEntries<E>().associateBy { it.id() }`. |
| `Colors.SPACER`, `DARK_SPACER` and the 16 Minecraft colours (`BLACK` to `WHITE`) typed `NamedTextColor` | Typed `TextColor`, same values. A `NamedTextColor` variable or parameter fed from them no longer compiles; declare `TextColor`, or use `NamedTextColor.RED` and so on. |
| `Rarity.displayName` and `Rarity.asComponent()` returned `TextComponent` | They return `Component`. |
| `LazyIntList(defaultValueGenerator: () -> Int)` | `LazyIntList(IntSupplier)`. A lambda (`LazyIntList { 0 }`) still compiles; a stored `() -> Int` needs `LazyIntList(generator::invoke)`. A negative index throws `IllegalArgumentException`. |
| `ComponentSqlLogger(level = ...)` with a logger named after the calling class | Pass the logger: `ComponentSqlLogger(ComponentLogger.logger("MyService"), level)`. |
| `dev.slne.surf.api.messages.ComponentMessage` (a Brigadier `Message` whose `getString()` returned a UUID prefix plus Gson JSON that only Velocity decoded; Paper showed the raw text) | Nothing. Fail a command with `SurfCommandUtil.failWithMessage(component)`; `WrapperCommandExceptionComponent.component` returns the original component. Minestom keeps `dev.slne.surf.api.minestom.command.exception.ComponentMessage` and `CommandAPI.failWithMessage`. |
| `SurfStandaloneApiImpl.dataFolder` (`api-data`) | Nothing; choose the data directory of your program yourself. |
| `SurfApiStandaloneBootstrap.bootstrap(application: PluginDescriptor?)` and `adopt(context, application: PluginDescriptor)`; the public classes `SurfStandaloneApiImpl` and `SurfStandaloneInstance` | `bootstrap(application: StandaloneApplication?)` and `adopt(context, application: StandaloneApplication)`, with `StandaloneApplication(name, basePackages, classLoader, dataDirectory)` for the four values of the descriptor. The two classes are internal; nothing replaces them, because `SurfApiStandaloneBootstrap` runs their lifecycle. |
| The `$DefaultImpls` classes of surf-api's interfaces (`SurfLifecycle$DefaultImpls` and the others) | Nothing. surf-api compiles with `-jvm-default=no-compatibility`: default methods stay JVM default methods, only the compatibility classes are gone. Kotlin code never names them; only bytecode compiled with `-jvm-default=disable` or by Java referenced them. |
| `SurfVisualizerArea` traced its outline between the unfloored corners, and `VoxelLineTracer.trace` never ended for a fractional delta along its longest axis | The outline snaps the X and Z of every corner to block coordinates. `trace` takes `ceil(longest delta)` steps, so it ends, and it throws `IllegalArgumentException` for a NaN or infinite coordinate; so do `addCornerLocation`, `setCornerLocations` and `initialCorners` for a corner with one. |
| `SurfMessageBundle.load()` registered no translation: it probed the classpath for the bundle directory instead of the base name and parsed the locale from the file extension | A bundle for `pathToBundle = "messages.example"` resolves at `messages/example[_<locale>].properties`, and its copies live under `<dataFolder>/messages/`; delete stale `<dataFolder>/messages_<locale>.properties` files from older versions. The unsuffixed file is the required fallback: a locale without an exact or language-only file renders the raw key without it. `load()` throws an `IllegalStateException` that names the file when one is unreadable or malformed. A repeated `load()` replaces the registration of the earlier one. |
| Paper: a `Block.pdc()` container was a copy of the block's data taken when it was created: it threw `Chunk reference is no longer valid!` once a garbage collection had run, two containers of one block overwrote each other's writes, and `readFromBytes` changed only the copy | The container is a live view of the data in the block's chunk: it works for as long as it is held, every container of one block sees the same data, and `readFromBytes` stores what it reads. Each call resolves the chunk and loads it if needed, so use the container on the thread that owns the block. |
| Paper: the six `SurfApiPaper.skipTimeSmoothly` overloads, one world or every world, each with a time to add, a time to add and a unit-less `Long` duration, or a `SkipOperation`. The three for every world skipped all worlds concurrently and returned `Map<World, TimeSkipResult>`. | `skipTimeSmoothly(world, timeToAdd, duration)` and `skipTimeSmoothly(world, skipOperation, duration)` with `duration: Duration? = null`. The skip takes about `duration`, at about one step per server tick (the steps are 50 ms of wall-clock time apart); `null` adds at most 100 world ticks per step. For a former `Long` duration, pass `40.ticks` for a literal (`dev.slne.surf.api.paper.coroutine.ticks` takes an `Int`), or `n.toInt().ticks` or `(n * 50).milliseconds` for a `Long`. To skip every world concurrently on a server build with world clocks (`World.getDefaultClock`): `coroutineScope { server.worlds.filter { it.defaultClock != null }.map { world -> async { api.skipTimeSmoothly(world, op) } }.awaitAll() }`. A skip of fewer than 100 ticks no longer throws `ArithmeticException`, and a cancelled or failed skip releases its world for the next one. `IllegalArgumentException` for a negative time to add, a negative or infinite `duration` and a skip past `Long.MAX_VALUE`, and on server builds with world clocks for a world without one, such as the nether. |
| `TimeSkipResult.toBoolean()`, `TimeSkipResult.FAILED` | `TimeSkipResult.isSuccess`. `FAILED` was never returned; drop its branch from a `when` over the result. |
| Paper: `dev.slne.surf.api.paper.permission.PermissionRegistry` with `create(permission)`, which added a Bukkit permission whenever it ran and failed the whole `object` for a node that was already registered | `dev.slne.surf.api.core.permission.PermissionRegistry` in `surf-api-core-api`, so one registry compiles on Paper, Minestom and Velocity; only the import changes. `create(permission, default = PermissionDefault.OP, description = null)` takes a `dev.slne.surf.api.core.permission.PermissionDefault` (`TRUE`, `FALSE`, `OP`, `NOT_OP`) and returns the node. A node that is already registered, by this registry, another registry, another plugin or `paper-plugin.yml`, stays as it is and does not fail; the first registration decides its default and description. Only Paper registers a Bukkit permission; Minestom, Velocity and standalone register nothing. The node registers when `create` runs, so an `object` touched in a bootstrapper or a `@BootstrapComponent` throws `IllegalStateException` now; touch it in the load phase or later. The ABI dump of `surf-api-paper-api` loses the class, its constructor and `create (Ljava/lang/String;)Ljava/lang/String;`. |
| `checkCallerClass(expected)` (facade `SurfUtil`) | Nothing. It compared the caller's caller, so it never guarded what its name said. |
| `getCallerClass()` and `getCallerClass(depth)` (facade `SurfUtil`) were public and counted frames differently, so `getCallerClass(0)` resolved one class further up than `getCallerClass()` | One `getCallerClass(depth = 0)`. It resolves the first class that is not the calling function's own class, so an overload, a private helper or a `$default` bridge of the caller never counts as the caller. `getCallerClass()` needs no change; an explicit depth counts from the calling class: `0` is the caller and each further level is one frame up the stack. |
| Paper: `getCallingPlugin(depth = 1)` resolved the caller's caller when it was called directly, and the caller only through a `$default` bridge such as the one of `namespacedKey(name)` | `getCallingPlugin(depth = 0)` resolves the plugin of the class that called it. `getCallingPlugin()` and `namespacedKey(name)` need no change. Remove an explicit depth, or count it from the calling class: `0` is the caller and each further level is one frame up the stack. |
| The logger of `runAtFixedRate`, `runWithFixedDelay` and `runUntil` was named after the caller's caller, or after the `Coroutine_utilKt` facade, depending on which arguments the call passed | It is named after the class that calls the function, whichever arguments are passed. |
| Paper: `PaginationDslBuilder.suspendSource(plugin, provider)` and `lazySuspendSource(plugin, provider)`, which ran the source on the plugin's main dispatcher | `suspendSource(scope, provider)` and `lazySuspendSource(scope, provider)` with the injected `CoroutineScope`. The source may suspend on any dispatcher, such as `Dispatchers.IO`. |
| An async pagination source rendered its page on the thread that completed it, so a source on a plugin scope rendered off the viewer's thread, and one on the main dispatcher rendered on the global region on Folia | `asyncSource`, `lazyAsyncSource`, `suspendSource` and `lazySuspendSource` hand their page to the viewer's thread on Paper, Folia and Minestom (the next tick of the player's scheduler). A failed or cancelled source shows an empty page and is logged once; a source still loading when the viewer closes the view or leaves is cancelled. Drop a `+ dispatchers.main` that only served the old rendering. |
| `pagination { }` (Paper and Minestom) was `inline`, and the five `PaginationSourceType` classes and the constructor and fields of `PaginationDslBuilder` were published for it | `pagination { }` is a regular function, `PaginationSourceType` is internal, and `PaginationDslBuilder` keeps only its configuration functions. Recompile; the calls are unchanged. The ABI dumps of `surf-api-paper-api` and `surf-api-minestom-api` lose the `PaginationDslBuilder` constructor, `applyTo` and the getters and setters of `elementFactory`, `orientation`, `pageSwitchHandler`, `simpleItemFactory` and `sourceType` (Paper also loses both `Plugin` overloads of `suspendSource` and `lazySuspendSource`), the `PaginationSourceType` interface with its `Computed`, `ComputedAsync`, `Lazy`, `LazyAsync` and `Static` classes, and the getter and setter of `PaginatedSurfViewContext.paginationStateBuilder`. |
| `ServiceUtil` (`serviceWithFallback`) and `checkInstantiationByServiceLoader()` in `dev.slne.surf.api.core.util` | Nothing. `ServiceUtil` only backed `requiredService<T>()`, and `checkInstantiationByServiceLoader()` guarded a class against construction outside `ServiceLoader`. Nothing is looked up that way any more (section 8). |
| The public constructors of the Minestom events `PlayerJoinEvent`, `PlayerQuitEvent`, `PlayerToggleFlightEvent`, `AsyncPlayerChatEvent`, `AsyncPlayerCountEvent` and `AsyncPlayerSpawnLocationEvent` | They are `@InternalSurfApi`: only surf-api creates these events, and a call from plugin code no longer compiles. Listen to the events as before; their other members are unchanged. The ABI dump of `surf-api-minestom-api` loses the six constructors. |
| `AsyncPlayerChatEvent.node` and `AsyncPlayerChatEvent.addListener(priority, listener)` (`Companion.getNode()`, `Companion.addListener` and `addListener$default`), and the `AsyncPlayerChatEventListener` typealias | A bean with a `@SurfEventHandler` method that takes `AsyncPlayerChatEvent` and may be `suspend`. `AsyncPlayerChatEvent` is now a `SurfAsyncEvent` and a `SurfCancellableEvent` that surf-api fires with `SurfEventBus.callAsync`. surf-api registers the bean when its plugin is enabled and unregisters it when the plugin is disabled; a listener from `addListener` stayed until its `Registration` was closed. `priority = n` becomes `@SurfEventHandler(priority = SurfEventPriority.X)`, where `LOWEST` runs first, as the lowest number did. Three behaviours differ: a handler skips a cancelled event unless it sets `ignoreCancelled = false`, where `addListener` listeners ran regardless; a `CancellationException` that a handler throws on its own is logged and the dispatch continues, where it aborted the dispatch; cancelling the coroutine that fires the event still stops it. The ABI dump of `surf-api-minestom-api` loses `AsyncPlayerChatEvent$Companion` with `addListener` and `addListener$default`, and `isCancelled` and `setCancelled` become non-final overrides. |
| `SuspendingEventNode` and its `Registration` (`dev.slne.surf.api.minestom.event`) | Nothing. Declare a `SurfAsyncEvent`, fire it with `SurfEventBus.callAsync`, and listen with `@SurfEventHandler` methods that may suspend. The ABI dump of `surf-api-minestom-api` loses `SuspendingEventNode` with its `Companion` field, its constructor, `addListener` and `addListener$default`, `SuspendingEventNode$Companion`, and `SuspendingEventNode$Registration` with `close`. |
| `dev.slne.surf.database.DatabaseManager` and `dev.slne.surf.database.database.DatabaseProvider` of the `dev.slne.surf:surf-database` library (JDBC with Hikari, a local SQLite file or an external server, plus Redis). surf-api never declared them, and the coordinate is not aliased. | Move the database logic into a microservice and inject `R2dbcDatabase` and `SurfMigrationRunner`, as for `DatabaseApi` (section 14). `surf-database-r2dbc` connects to MariaDB or PostgreSQL only, so a SQLite file needs a server database. The settings move from `connection-config.yml` to `database.yml`. `DatabaseManager.redisProvider` becomes the injected `RedisApi` (section 13); its packets and handlers become surf-nats events. |
| `getMicroservice<M>()` | Constructor injection (section 8) of what the call read from the instance: `getMicroservice<M>().database` becomes the injected `R2dbcDatabase`, and the name and data directory come from the `MicroserviceInfo` bean (section 14). |
| Minestom `ArgumentSuggestions.stringCollection`, `stringCollectionAsync`, `stringsWithTooltipsCollection`, `stringsWithTooltipsCollectionAsync` and `SafeSuggestions.suggestCollection`, `suggestCollectionAsync`, `tooltipCollection`, `tooltipCollectionAsync`, aliases that only served Java call sites | The overload they forwarded to: `ArgumentSuggestions.strings { }`, `stringsAsync { }`, `stringsWithTooltips { }`, `stringsWithTooltipsAsync { }` and `SafeSuggestions.suggest { }`, `suggestAsync { }`, `tooltips { }`, `tooltipsAsync { }` with the same lambda. The ABI dump of `surf-api-minestom-api` loses the eight functions. |
| `TransformingObjectSet` and `TransformingSet2ObjectSet` in `dev.slne.surf.api.core.api.collection` and `dev.slne.surf.api.core.collection` (a `MutableSet` view with a transformer per direction) | Guava (`com.google.guava:guava`, which `surf-api-core-api` declares `compileOnlyApi`; see section 19): `Sets.filter(set, predicate)` for a live filtered `Set`, `Collections2.transform(collection, function)` for a live transformed `Collection` that supports removal but not `add`, or `Iterables.transform(iterable, function)` to read only. Both classes broke the `Set` contract: `TransformingObjectSet` returned a `null` from its transformer as an element and wrote a `null` from the other transformer into the base set on `add`, and `TransformingSet2ObjectSet` skipped such elements while iterating but counted them in `size`. A two-way mapped `Set` view has no Guava counterpart. |
| `RandomSelector.fromIterable`, `fromWeightedIterable` and `fromFlow` overloads that took a Commons Math `org.apache.commons.math3.random.RandomGenerator`, and the public `Jdk2ApacheRandomGenerator`, `toApache()` and `toApacheNullable()` | The overloads with a `java.util.random.RandomGenerator?` (default `null`) stay. Pass `java.util.Random` or any other JDK generator. A Commons Math generator has no direct replacement; adapt it with an `object : java.util.random.RandomGenerator` that forwards `nextLong()`. Without a generator, a selector no longer draws from a shared `Well19937c`, which was not thread-safe, but from `ThreadLocalRandom` on the calling thread, so one selector is safe to share between threads. A generator you pass in must be thread-safe for that. The ABI dump of `surf-api-common-api` loses the four Apache overloads of the factories, `Jdk2ApacheRandomGenerator` and `Jdk2ApacheRandomGeneratorKt`. |
| Paper: `dev.slne.surf.api.paper.hook.papi.expansion.PapiExpansion` (the hand-built expansion class) and `PapiPlaceholder` | `ManualPlaceholderExpansion` and `ManualPlaceholder` in `dev.slne.surf.api.paper.placeholder`; their functions return `Component?` (section 17). |
| Paper: `SurfPaperPAPIHook`, and its public `Companion` that held the internal `instance` | `dev.slne.surf.api.paper.placeholder.SurfPlaceholderHook`; inject it (section 17). |
| Minestom: the `identifier` parameter of `ResourceArgument(nodeName, identifier, registry)` and of `resourceArgument(nodeName, identifier, registry, ...)` | `ResourceArgument(nodeName, registry)` and `resourceArgument(nodeName, registry, ...)`. The key comes from `registry.key()` and names the registry in the `Unknown <registry>` failure. The client receives the vanilla `resource` parser only for a built-in Minecraft registry; entries of any other registry are declared as resource locations, so a registry the client does not know no longer disconnects the players who receive the command tree. |
| Paper: `TextDisplaySettings.backgroundColor` was a `TextColor`, which has no alpha channel: the default `TextColor.color(0x40000000)` reached the client as `0x000000`, a fully transparent background, and a translucent one could not be set | `backgroundColor` is an `ARGBLike`, and the default is `ShadowColor.shadowColor(0x40000000)` (black at 25% opacity). Assign `ShadowColor.shadowColor(0x80123456.toInt())`, `ShadowColor.shadowColor(textColor, alpha)` or any other `ARGBLike`; a `TextColor` no longer compiles. The three version bridges write the colour as `0xAARRGGBB`, so the alpha reaches the client. The ABI dump of `surf-api-paper-api` loses `getBackgroundColor()` and `setBackgroundColor(TextColor)`; the `ARGBLike` versions replace them. |
| Paper: `PacketOperation.plus` appended its operand to the receiver and returned the receiver | `plus` returns a new operation and leaves both operands unchanged. A statement `op + other` whose result is discarded used to extend `op`; it now has no effect, and the compiler does not warn. Rewrite it as `op += other` (or `op.add(other)`), and search for discarded `+` on `PacketOperation` values. Code that uses the result (`return a + b`, `val c = a + b`) is unaffected, except that `a` no longer carries `b`. The ABI dump of `surf-api-paper-api` shows `plus` as abstract: it no longer has a default body. `PacketOperation` is `@ApiStatus.NonExtendable`, so only surf-api implements it. |
| Paper: `PacketOperation` had no `plusAssign`; only the mutating `plus` appended in place | `operator fun plusAssign(other)` appends to the receiver: `op += other`. It resolves for a `val` only; on a `var`, Kotlin reports an ambiguity between `plus` and `plusAssign`, so write `var = var + other` to replace the variable, or `add`. The ABI dump of `surf-api-paper-api` gains `plusAssign`. |
| Paper: `SurfGlowingApi.makeGlowing(targetId: Int, teamId: String, viewer, color, otherFlags)`, which took a raw entity id, a scoreboard team id and entity flags | Nothing. Use `makeGlowing(target: Entity, viewer, color)`, `makeGlowing(block, viewer, color)` or `makeGlowing(location, viewer, color)`; surf-api derives the team id and the flags itself. The ABI dump of `surf-api-paper-api` loses the function and its `makeGlowing$default`. |
| Paper: `SurfGlowingApi` took only the first entity of a color out of a viewer's glow team, so further ones kept the team color and had no collision on that client | Nothing. Every entity leaves the glow team when its glow is removed or set to no color. When another team has taken the entry since, surf-api drops the removal of that entry from the glow team, because the client disconnects on such a removal. |
| Minestom: `Int.ticks` (`dev.slne.surf.api.minestom.coroutine`) was `n * 50 - 25` milliseconds | `Int.ticks` is exactly `n * 50` milliseconds, as on Paper, so a `Duration` built from it is 25 ms per tick longer. `delay(n.ticks)` on `MinestomDispatchers.Main` is a wall-clock delay of `n * 50` ms, so it can resume a tick later than before, and it does not count server ticks on any dispatcher. Wait for real ticks with `delayTicks(n)`. |
| Waiting for ticks on Paper and Minestom: `delay(n.ticks)`, which waits wall-clock time off the server's tick clock | `delayTicks(n)` (`dev.slne.surf.api.paper.coroutine` and `dev.slne.surf.api.minestom.coroutine`) suspends for `n` ticks of the scheduler that owns the current coroutine context. Paper: `PaperDispatchers.main` counts on the global scheduler (the server thread, on Folia the global region), `region(…)` on the region's scheduler, `entity(…)` on the entity's scheduler, and any other dispatcher on the plugin's global scheduler. Minestom has no entity dispatcher, so `delayTicks(n)` counts on the server scheduler and `Entity.delayTicks(n)` on the entity's own scheduler. The caller resumes on its own dispatcher. `delayTicks(0)` returns at once and a negative count throws `IllegalArgumentException`. On Paper a wait is cancelled with a `CancellationException` when the plugin is disabled, and a wait on an entity when the entity is removed (Paper silently drops the delayed tasks of a disabled plugin); on Minestom a wait on an entity is cancelled when the entity is removed. A lifecycle hook must not wait for ticks, because none passes while it blocks the thread. The ABI dumps of `surf-api-paper-api` and `surf-api-minestom-api` gain `DelayTicksKt.delayTicks` (Minestom also `Entity_schedulerKt.delayTicks`) and lose nothing. |
| Minestom: `Collection<Acquirable<T>>.asyncSuspend(block: (Collection<T>) -> R)` (`dev.slne.surf.api.minestom.coroutine`), which shared its name with the synchronised `Acquirable<T>.asyncSuspend` but synchronised nothing: it acquired and released the elements one at a time, and `block` ran afterwards on the IO dispatcher, outside every element's tick thread | No collection form of `asyncSuspend` replaces it. For entities, `entities.withEntities { entity -> … }` (`Collection<T : Entity>.withEntities`, same package) runs `block` for each entity on that entity's own scheduler and collects one result per entity, in order. `Acquirable<T>.asyncSuspend(block)` and `AcquirableSource<T>.asyncSuspend(block)` stay: they run `block` while the element's owning thread is held. For other acquirables, call it once per element and return what you need from each, as in `acquirables.map { acquirable -> acquirable.asyncSuspend { element -> snapshot(element) } }`; work on the snapshots afterwards. The ABI dump of `surf-api-minestom-api` loses the one `asyncSuspend (Ljava/util/Collection;Lkotlin/jvm/functions/Function1;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;` line of `UtilKt` and gains nothing. |
| Velocity: `SurfApiVelocity.executorService` (`getExecutorService()`), surf-api's own `ExecutorService`, and its implementation in `SurfApiVelocityImpl` | Nothing; it was an implementation detail of surf-api. Run blocking work on a coroutine dispatcher (`Dispatchers.IO`), or create an executor of your own. `SurfApiVelocity` is annotated `@ApiStatus.NonExtendable` now: inject it, and do not implement it. The ABI dump of `surf-api-velocity-api` loses `getExecutorService`. bStats `Metrics` stays public. |
| Paper visualizers: `createSingleLocationVisualizer(location)`, `createMultiLocationVisualizer(world)` and `createAreaVisualizer(world, initialSettings, initialEdges, useHighestYBlock, placeDelay)`, `Vector3d` in the multi and area visualizers, and `DisplaySettings.build()` | The three factories take the owning plugin first: `createSingleLocationVisualizer(plugin, location)`, `createMultiLocationVisualizer(plugin, world)`, `createAreaVisualizer(plugin, world, initialSettings, initialCorners, useHighestYBlock, placeDelay)`; `initialEdges` is `initialCorners`. A visualizer closes when its plugin is disabled (`PluginDisableEvent`), an area visualizer included. `SurfVisualizerMultipleLocations` (`visualLocations`, `addVisualLocation`, `addVisualLocations`, `removeVisualLocation`) and `SurfVisualizerArea` (`cornerLocations`, `addCornerLocation`, `removeCornerLocation`, `setCornerLocations`) take `io.papermc.paper.math.FinePosition` instead of `Vector3d`; the world is fixed when the visualizer is created, and a `Location` is a `FinePosition`, so `Location.toVector3d()` calls can go. The visualizers copy what they receive: changing a passed `Location`, `FinePosition` or settings object after the call no longer changes the visualizer, and `SurfVisualizerSingleLocation.location` and `settings` and `SurfVisualizerArea.settings` return copies, so `visualizer.settings.scale = ...` has no effect: use `settings { }` or assign the settings. Block data of the settings are copied as well. `SurfVisualizerMultipleLocations.visualLocations` and `SurfVisualizerArea.cornerLocations` return snapshots of immutable positions. A visualizer created for a plugin that is already disabled is not closed automatically. The mutators of `SurfVisualizerArea` throw `IllegalStateException` once the visualizer is closed; they used to change a closed visualizer silently. The area outline is still the convex hull of the corners. `DisplaySettings.build()` is internal: build settings with `BlockDisplaySettings.create { }` and the like. The ABI dump of `surf-api-paper-api` loses `createSingleLocationVisualizer (Lorg/bukkit/Location;)`, `createMultiLocationVisualizer (Lorg/bukkit/World;)`, `createAreaVisualizer-9VgGkz4` with its `$default`, the `Vector3d` overloads of `addCornerLocation`, `removeCornerLocation`, `addVisualLocation` (with its lambda overload and `$default`) and `removeVisualLocation`, and the public `build ()` of `DisplaySettings`, `BlockDisplaySettings`, `ItemDisplaySettings` and `TextDisplaySettings` with their synthetic bridges; the `FinePosition` and `Plugin` versions, `createAreaVisualizer-17CK4j0` among them, replace them. |
| Paper NMS: `SurfPaperNmsPortalBridge.findNearestNetherPortal(world, x, y, z, searchRadius, minX, minZ, maxXExclusive, maxZExclusive)` and `createNetherPortal(world, x, y, z, axisX, creationRadius)`, which took the position and the extent as eight and four loose `Int`s | `findNearestNetherPortal(world, position, searchRadius, bounds)` and `createNetherPortal(world, position, axisX, creationRadius)`. `position` is an `io.papermc.paper.math.BlockPosition` (`Position.block(x, y, z)`). `bounds` is an `org.bukkit.util.BoundingBox?` and defaults to `null`, which accepts every position, as `Int.MIN_VALUE`/`Int.MAX_VALUE` did. The extent stays half-open on X and Z (`minX <= x < maxX`, `minZ <= z < maxZ`) and the Y extent of the box is ignored, so `BoundingBox(minX.toDouble(), 0.0, minZ.toDouble(), maxXExclusive.toDouble(), 0.0, maxZExclusive.toDouble())` reproduces the old call. The ABI dump of `surf-api-paper-api` loses `createNetherPortal (Lorg/bukkit/World;IIIZI)` and `findNearestNetherPortal (Lorg/bukkit/World;IIIIIIII)`; the `BlockPosition` versions and `findNearestNetherPortal$default` replace them. |
| Paper NMS: `SurfPaperNmsEntityBridge.restoreVehicle(world, nbt, x, y, z, yaw, pitch)` | `restoreVehicle(world, nbt, position, yaw, pitch)` with an `io.papermc.paper.math.FinePosition`; a `Location` is one, so pass it as it is. The ABI dump of `surf-api-paper-api` loses `restoreVehicle (Lorg/bukkit/World;[BDDDFF)`; the `FinePosition` version replaces it. |
| Paper NMS: `SurfPaperNmsPlayerPackets.openSignEditor(position, frontSide: Boolean)`, `SignBlockUpdateSettings.setText(text, front: Boolean)`, and the `entityId` of `SurfPaperNmsSpawnPackets.updateSign(entityId, position, settings)`, which no version bridge ever read | `openSignEditor(position, side)` and `setText(text, side)` take an `org.bukkit.block.sign.Side`: `true` becomes `Side.FRONT`, `false` becomes `Side.BACK`. `updateSign(position, settings)` has no entity id, and neither has its lambda overload. The ABI dump of `surf-api-paper-api` loses `openSignEditor (Lio/papermc/paper/math/BlockPosition;Z)`, `setText (…SignText;Z)` and both `updateSign (ILio/papermc/paper/math/BlockPosition;…)` overloads; the `Side` and entity-id-free versions replace them. |
| Paper NMS: the `swallowExceptions` parameter (default `true`) of `SurfPaperNmsPlayerBridge.removeAllTrackedEntities`, `removeAllTrackedPlayers`, `restoreAllTrackedEntities`, `restoreAllTrackedPlayers` and `resyncVehicleState` | The parameter is gone and the functions always behave as with `true`: a tracker or entity that throws is skipped and the remaining ones are still processed. A caller that passed `false` to see the exception no longer gets it. The ABI dump of `surf-api-paper-api` loses the `Z` overloads and the five `$default` synthetics; the single-parameter versions replace them. |
| Paper NMS: `Toast { … }` (`Toast.Companion.invoke`), and the builder `Toast.Companion.Builder` | `toast { … }` (`dev.slne.surf.api.paper.nms.bridges.packets.player.toast.toast`), whose receiver is `Toast.Builder`. `Toast` has no companion any more, so a call `Toast { … }` no longer compiles. The ABI dump of `surf-api-paper-api` loses `Toast.Companion` (the field, `Toast$Companion.invoke` and `Toast$Companion$Builder`) and gains `Toast$Builder`; `ToastKt.toast` keeps its signature. |
| Paper: the opt-in marker `dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi`, which marked `SurfPaperVisualizerApi`, `getByUid<T>`, `SurfVisualizer`, `SurfVisualizerSingleLocation`, `SurfVisualizerMultipleLocations`, `SurfVisualizerArea` and `UpdateStrategy` | Nothing. The visualizer API is no longer experimental and needs no opt-in; delete `@OptIn(ExperimentalVisualizerApi::class)`, `@file:OptIn(ExperimentalVisualizerApi::class)` and `optIn.add("dev.slne.surf.api.paper.visualizer.visualizer.ExperimentalVisualizerApi")` from your code and build files. The import no longer resolves, so remove it too. The ABI dump of `surf-api-paper-api` loses the `ExperimentalVisualizerApi` annotation class. |
| Paper: `withSuspendPlayerRequirement(scope, allowIfNonPlayer, requirement)` (`dev.slne.surf.api.paper.command.requirement`), its `@InternalSurfApi` service `SuspendRequirementService` with the bean `SuspendRequirementServiceImpl`, and the command-tree blocker behind them: `CommandSendPacketBlockerListener` in `surf-api-paper-nms-api`, which held a player's command tree back until the suspending requirements had been evaluated | The synchronous `withRequirement { sender -> … }` of CommandAPI, which runs on every command-tree send and every execution, so it must stay cheap and must not suspend. Load slow data ahead of time (on join, or when it changes), read the cached value in the requirement and call `Player.updateCommands()` after it changed. `withSuspendPlayerRequirement` also checked only the cached result at execution time, so the replacement loses no execution-time check. The ABI dump of `surf-api-paper-api` loses `SuspendCommandRequirementsKt`, with `withSuspendPlayerRequirement` and its `$default` synthetic, and gains nothing. |
| `UtcInstantDateTimeSerializer`, the open base class of `OffsetDateTimeSerializer` and `ZonedDateTimeSerializer`, and `JavaUUIDStringSerializer.fromUUID(uuid)` and `fromString(input)` | Nothing for the base class: both time serializers implement `KSerializer` directly and write ISO-8601 text (see "Further serializer changes" in section 20). For the helpers, `uuid.toString().replace("-", "")` replaces `fromUUID`. `fromString` read the dashed and the undashed form, and `UUID.fromString(input)` reads only the dashed one, so replace it with `Json.decodeFromString(JavaUUIDStringSerializer, "\"$input\"")`, which reads both, or keep `UUID.fromString(input)` where the text is always dashed. The ABI dump of `surf-api-serialization-api` loses `UtcInstantDateTimeSerializer` with its constructor, `deserialize`, `serialize`, `getDescriptor` and the abstract `toInstant` and `fromInstant`, the `toInstant` and `fromInstant` bridges of the two time serializers, and `fromUUID` and `fromString` of `JavaUUIDStringSerializer`. |
| Minestom: `dev.slne.surf.api.minestom.command.exception.CommandSyntaxException`, which shared its simple name with Brigadier's, so a `catch` of the wrong type compiled and never fired, and `WrapperCommandSyntaxException` | `CommandFailureException(component, input, cursor, cause)` in the same package, with the constructor of the old exception. Throw it directly; there is no wrapper. `CommandAPI.failWithString` and `failWithMessage` throw it, and a `CustomArgument` parser, a suspending executor and a `SuggestionsBranch` report or reject with it. Change the import and every `catch`, `assertThrows` and `is` check of the surf type; Brigadier's `CommandSyntaxException` is unaffected. The ABI dump of `surf-api-minestom-api` loses `CommandSyntaxException` and `WrapperCommandSyntaxException` with their companions and gains `CommandFailureException` with its companion. |
| Paper: `CommandArguments.awaitAsyncPlayerProfileOptional(nodeName)` (`dev.slne.surf.api.paper.command.util`), which threw `NoSuchElementException` for an empty profile list | `awaitAsyncPlayerProfileOrNull(nodeName)`, named like `awaitingOrNull`. It returns `null` for an absent argument and for an empty profile list. `awaitAsyncPlayerProfile` throws `IllegalStateException` in both cases. A caller that caught `NoSuchElementException` checks for `null` instead. The ABI dump of `surf-api-paper-api` loses `awaitAsyncPlayerProfileOptional`; `awaitAsyncPlayerProfileOrNull` replaces it. |
| Paper: `BlockStateSerializer` (`dev.slne.surf.api.paper.serializer.bukkit.blockstate`) | `BlockDataSerializer`. `BlockStateSerializer` wrote the block data string of a state and read it back as an unplaced `BlockState` without its block-entity content, such as the text of a sign. `BlockDataSerializer` writes and reads the same string as `BlockData`, so a stored string stays readable; a value stored under the serial name `surf.api.bukkit.BlockState`, for example as a polymorphic discriminator, no longer resolves, and only its encoded string reads through `BlockDataSerializer`. Serialize a `BlockState` as `state.blockData`, and call `blockData.createBlockState()` where a state is needed; save block-entity content with a serializer of your own. The ABI dump of `surf-api-paper-api` loses `BlockStateSerializer`. |
| Paper: `Location.distanceSqt(other)` (`dev.slne.surf.api.paper.util`), a misspelled alias | Bukkit's `Location.distanceSquared(other)`. The ABI dump of `surf-api-paper-api` loses `distanceSqt`. |
| Paper: `Location.readableString(showRotation)` (`dev.slne.surf.api.paper.util`), which printed `world:(x, y, z)` with the default locale of the JVM, so a German locale printed `1,50` next to the `, ` separator, while `location.readableString()` resolved to the `Position` overload and printed `x, y, z` | `Location.readableString(decimals = 2, includeWorld = false, includeRotation = false)`, which prints every value with `Locale.ROOT` and the same `x, y, z` as `Position.readableString`. `readableString(false)` becomes `readableString(includeWorld = true)` and `readableString(true)` becomes `readableString(includeWorld = true, includeRotation = true)`; the text of both is unchanged apart from the locale. The overload moved from `UtilBukkit` to `Position_utilKt`. The ABI dump of `surf-api-paper-api` loses `readableString (Lorg/bukkit/Location;Z)` and gains `readableString (Lorg/bukkit/Location;IZZ)` with its `$default` synthetic. |
| Paper: `Collection<Vector3i>.computeHighestYBlock(world)` (`dev.slne.surf.api.paper.util`), which copied a `ChunkSnapshot` per chunk and ran on surf-api's own dispatchers | `computeHighestYBlock(plugin, world)`. It loads each chunk asynchronously and reads the motion-blocking heightmap on the thread that owns it, so it works from any thread, also on Folia. The region work runs on the dispatchers of `plugin`, which cancel it when `plugin` is disabled. It fails with `IllegalStateException` if `plugin` does not run on surf-api. The ABI dump of `surf-api-paper-api` replaces `computeHighestYBlock (Collection;World;Continuation)` with `computeHighestYBlock (Collection;Plugin;World;Continuation)`. |
| Paper NMS: the enum `PlayerChatMessageMirror.FilterMask.TYPE` | `PlayerChatMessageMirror.FilterMask.Type`, with the same entries `PASS_THROUGH`, `FULLY_FILTERED` and `PARTIALLY_FILTERED`. The serialized name of an entry does not change. Change every reference to the type, such as `FilterMask.TYPE.PASS_THROUGH`; `filterMask.type` and the `type` constructor parameter keep their names. The ABI dump of `surf-api-paper-api` loses `PlayerChatMessageMirror$FilterMask$TYPE` and every signature that mentions it, and gains `PlayerChatMessageMirror$FilterMask$Type` with the same members. |
| Minestom: the public `*Feature` classes with their companions (`ConsoleFeature`, `LuckPermsFeature`, `NpcFeature`, `PlayerVisibilityFeature`, `PluginsFeature`, `SignedChatFeature`, `SparkFeature`), `NpcDisplaySync`, and the Mixin hooks and helpers under `dev.slne.surf.api.minestom.server.impl` (`CommandAPIHook`, `CommandAPITranslations`, `ConfigurationPhaseHook`, `EntityTickFilter`, `EntityViewerLookup` with `EntityPositionResolver`, `SkylightSuppression` with `DisabledSkyLight`, `SurfPlayerProviders`, `SurfMixinAgent`, `InstrumentationMixinService`, `InstrumentationGlobalPropertyService`, `ConnectionManagerDuck`, `EntityTrackerEntryDuck`) | `@InternalSurfApi`: a call from server or plugin code no longer compiles. Install a feature with its `withXxx()` call in `surfMinestomServer { }`; the settings lambda is unchanged. `LuckPermsFeature.instance`, `luckPerms`, `permissionValue` and `loadedUser` have no replacement on the feature: inject the `LuckPerms` or `SurfLuckPerms` bean of the root context. The seven feature modules publish an ABI dump now (`surf-api-minestom-<feature>-impl.api`) that lists only the `withXxx` functions and their `…FeatureBuilder` (`withNpc()` has none), and the dump of `surf-api-minestom-impl` loses the hooks and helpers listed here. |
| Minestom: `Argument.toDefinition()`, `CommandAPICommand.toDefinition()`, `CommandTree.toDefinition()` and `UnsupportedArgumentType` | `@InternalSurfApi`. They compile a command for the platform and stand in for the parser of a literal or signed-message argument; register commands as beans and surf-api compiles them (section 17). |
| Minestom: `DialogCallbacks.dispatch(player, key, payload)` | `@InternalSurfApi`. A dialog button click reaches its callback through surf-api's own listener; register callbacks with `register`, `action` and `dynamicAction`, and take one back with `unregister`. |
| Minestom: `MannequinNpcFactory.installProvider(provider)`, with `MannequinNpcFactory` and `MannequinNpcSettings` | `@InternalSurfApi`. The NPC feature installs the factory while it is loaded; spawn an NPC with `mannequinNpc(name, instance, position) { }`. |
| Minestom: `MannequinNpc.spawn()` and `MannequinNpc.updateNewViewer(player)`, inherited from the StomNPCs entity class | Nothing. `mannequinNpc { }` spawns the NPC, and Minestom shows the entity to a player who comes into view. `MannequinNpc` is an interface without these members; read the entity through `npc.entity`. |
| Minestom: `anyExecutionInfoExecutorSuspend`, `playerExecutionInfoExecutorSuspend` and `consoleExecutionInfoExecutorSuspend` (`dev.slne.surf.api.minestom.command.dsl`) | `anyExecutionInfoSuspend`, `playerExecutionInfoSuspend` and `consoleExecutionInfoSuspend`, with the same parameters and both `scope` shapes. The ABI dump of `surf-api-minestom-api` loses the nine lines of the old names (each name with its `() -> CoroutineScope` overload, its `CoroutineScope` overload and its `$default` synthetic) and gains the nine lines of the new ones. |
| Velocity: `anyExecutorSuspend`, `playerExecutorSuspend` and `consoleExecutorSuspend` took `scope: CoroutineScope = defaultScope`; Paper: the eight `*ExecutorSuspend` functions took only a `scope: CoroutineScopeProvider` | Every platform takes `scope: () -> CoroutineScope` with the default scope of the platform (Paper: the declaring plugin's scope; Velocity and Minestom: surf-api's shared scope) and has an overload that takes a `scope: CoroutineScope` without a default. Calls compile as before, so only the bytecode changes: recompile. The failure handling of a Paper or Velocity executor is no longer inlined into the plugin, which calls the public `handleCommandFailure` of surf-api instead. The ABI dump of `surf-api-velocity-api` loses the three `$default` synthetics that took a `CoroutineScope`, and gains the three `() -> CoroutineScope` overloads, their `$default` synthetics and `handleCommandFailure`; the dump of `surf-api-paper-api` gains the eight `CoroutineScope` overloads and `handleCommandFailure`, and loses nothing. |
| Minestom: `minestomScope`, `minestomAsyncScope` and `minestomBlockingScope` (`dev.slne.surf.api.minestom.coroutine`) | `@InternalSurfApi`. The scopes belong to no plugin and nothing cancels them, so work started there outlives the plugin's beans and class loader. Launch in the plugin's injected `CoroutineScope` (`SurfMinestomPlugin.scope`), which ends with the plugin. The executor, suggestion and parser defaults keep using `minestomAsyncScope`: pass the injected scope as `scope` to tie one to the plugin. The ABI dump of `surf-api-minestom-api` loses the three getters and with them the class `MinestomScopeProviderKt`. |
| Minestom: `ServerProcess.launch` (`dev.slne.surf.api.minestom.coroutine`), which launched into `minestomScope` | Launch in the plugin's injected `CoroutineScope` (`SurfMinestomPlugin.scope`), which ends with the plugin. The ABI dump of `surf-api-minestom-api` loses `launch` and its `$default` synthetic. |
| Paper: the surf-bus events `PlayerAfkStateChangeEvent` (`dev.slne.surf.api.paper.event.common`), `PlayerJoinMessageEvent` and `PlayerQuitMessageEvent` (`dev.slne.surf.api.paper.event.common.connection`) and `PlayerDeathMessageEvent` (`dev.slne.surf.api.paper.event.common.death`), which surf-api never fired | Nothing in surf-api, which declares only events that it fires itself. surf-core's Paper plugin fires the three message events, and they move into surf-core's Paper API when it migrates to 4.0. For AFK changes, surf-core has its own `AfkStateChangeEvent` (`playerUuid`, `isAfk`). The ABI dump of `surf-api-paper-api` loses the four classes. |

### `@NmsUseWithCaution` declarations carry no binary guarantee

Every declaration under `@NmsUseWithCaution` (`dev.slne.surf.api.paper.nms`) stays in the ABI dump
of `surf-api-paper-api`, but a 4.x minor release may remove or change it, because a new Minecraft
version can force a bridge to change. The zero-deletion rule for the dump does not apply to these
declarations; every other public declaration falls under the rule from 4.0.x on. The marker stays a
warning: code that calls such a declaration compiles, and you opt in with
`@OptIn(NmsUseWithCaution::class)` to silence it. Recompile against each minor release you update
to.

### Interfaces that only surf-api implements are `@ApiStatus.NonExtendable`

Every interface that only surf-api implements, such as the `@SurfApiBean` services, the field
handles, `RandomSelector` and `FastCompoundBinaryTag`, is annotated `@ApiStatus.NonExtendable`, so
surf-api can add a member to it in a minor release; interfaces that you implement, such as
callbacks, listeners and lifecycle hooks, stay open.

### Nested values in the kotlinx serializers resolve through the serializers module

The serializers of `surf-api-serialization-api` and the Paper serializers write a nested UUID,
`Component`, `Key`, `URI`, `BigInteger`, `InetAddress`, `LocalDate` or `LocalTime` through a
`ContextualSerializer`. The surf-api serializer stays the fallback, so a format without a matching
contextual serializer writes the same as in 3.x. A contextual serializer in the format's module now
wins.

**Redis JSON changes shape.** surf-redis registers `JavaUUIDStringSerializer` for `UUID`, so a UUID
nested in `PlayerSerializer`, `OfflinePlayerSerializer`, `LocationSerializer` or
`AdventureResourcePackInfoSerializer` is now a string where it was a byte array:

```json
// before
{"world_uuid":[0,17,34,51,68,85,102,119,-120,-103,-86,-69,-52,-35,-18,-1],"x":1.0,...}
// after
{"world_uuid":"00112233-4455-6677-8899-aabbccddeeff","x":1.0,...}
```

Values written by 3.x cannot be read back. A decoder that accepts both shapes would add work to
every read of a value 4.0 wrote, so `JavaUUIDStringSerializer` reads only the string and a left-over
3.x value fails to decode with a `SerializationException`. The same holds for an `OffsetDateTime`
or `ZonedDateTime`: 3.x wrote the epoch second, 4.0 writes ISO-8601 text and reads nothing else.

**Required step: delete the affected keys before the first 4.0 start.** Stop every 3.x node first,
so that none writes a byte-array value again. Then delete:

- every key under `surf-redis:sync:`, the keys of all `SyncValue`, `SyncList`, `SyncSet` and
  `SyncMap` structures, including their snapshots and streams;
- every key of each `SimpleRedisCache` and `SimpleSetRedisCache` namespace whose values contain a
  `Location`, `OfflinePlayer`, `Player`, `AdventureResourcePackInfo`, `OffsetDateTime`,
  `ZonedDateTime`, `ItemStack`, `PublicKey`, or an `InetAddress` that `InetAddressBytesSerializer`
  writes; for the last three see "JSON holds byte arrays as Base64" below. In 3.x the keys have
  the form `<namespace>:{<namespace>}:*`, with each `:` of the namespace written as `_`; from 4.0
  the namespace is used verbatim.

```bash
redis-cli --scan --pattern 'surf-redis:sync:*' |
    while IFS= read -r key; do redis-cli DEL "$key"; done
redis-cli --scan --pattern 'players:{players}:*' |
    while IFS= read -r key; do redis-cli DEL "$key"; done
```

The second command is the example for a cache namespace `players`; run one such command per
affected namespace. The loop reads one key per line, so a key that contains a space, a quote or a
backslash is deleted as a whole; `xargs` would split or reject such a key and leave its 3.x value in
place, where 4.0 cannot read it. Each `DEL` takes a single key: the keys of one sync
structure carry no common hash tag, so on a Redis Cluster a `DEL` of several keys fails with
`CROSSSLOT`. `--scan` reads one node only, so on a Redis Cluster run the commands against every
primary, and give the `redis-cli` that runs `DEL` the same `-h`, `-p` and authentication options
as the one that scans. A structure or cache is empty after the deletion.

Further serializer changes:

- `SurfPaperSerializerModule.bukkit` registers the Location, ItemStack, OfflinePlayer and BlockData
  serializers as contextual serializers; `SurfPaperSerializerModule.all` adds
  `SurfSerializerModule.all`.
- `AdventureTextColorSerializer` rejects a value outside `0` to `0xFFFFFF` with a
  `SerializationException`; it used to truncate it.
- `InetSocketAddressSerializer` performs no DNS lookup. The encoded shape (`hostname` and `port`)
  is unchanged, so 3.x values still decode. It writes the host string, which is the host name the
  address was created with or that a reverse lookup cached, otherwise the address literal; it used
  to run a reverse lookup on every write. A host name, a reverse-lookup name written by 3.x
  included, decodes to an unresolved `InetSocketAddress` (`isUnresolved` is true, `address` is
  `null`); resolve the name yourself where you need an address. An IP literal, an IPv6 scope
  included, still decodes to a resolved address. A blank `hostname`, a missing field and a port
  outside 0 to 65535 throw a `SerializationException`.
- `InetAddressSerializer` performs no DNS lookup. The encoded shape (the address string) is
  unchanged, so 3.x values still decode; 3.x wrote only address literals. Decoding accepts only an
  IPv4 or IPv6 literal, with a numeric IPv6 scope or the name of an existing local interface, and
  throws a `SerializationException` for a host name, which it used to resolve.
  `Inet4AddressSerializer` and `Inet6AddressSerializer` inherit this through their fallback when
  the format has no `InetAddress` serializer of its own. Keep a host name in an `InetSocketAddress`
  or a `String` and resolve it where you connect.
- New: `BigDecimalStringSerializer` (`BigDecimal.toString()`) and `InetAddressBytesSerializer` (the
  raw 4 or 16 address bytes).
- `OffsetDateTimeSerializer` and `ZonedDateTimeSerializer` write lossless ISO-8601 text, for
  example `"2026-11-21T13:37:42.123456789+01:00[Europe/Berlin]"`. Offset, zone and nanoseconds
  survive a round trip. 3.x wrote the epoch second as a `Long`, which dropped the sub-second part
  and decoded in the system zone. **3.x time values are not read, in JSON or in any other
  format:** an integer where 4.0 expects the text throws a `SerializationException`. Rewrite every
  persisted `OffsetDateTime` and `ZonedDateTime` value that these serializers wrote before the
  first 4.0 start, or let the owning code write it again. The serial names are unchanged.
- Every decoder of `surf-api-serialization-api` throws a `SerializationException` for malformed
  input. JSON already wraps what a custom serializer throws into a `JsonDecodingException`, so
  only a binary format such as CBOR lets the original exception through:
  `DateTimeException`, `NumberFormatException`, `IllegalArgumentException`,
  `IllegalStateException`, `ArrayIndexOutOfBoundsException`, `InvalidKeySpecException`,
  `NoSuchAlgorithmException`, `MalformedURLException`, Adventure's `InvalidKeyException` and Gson's
  `JsonParseException`. A missing field of a class-shaped value is a `MissingFieldException`, any
  other malformed value a `SerializationException`. The original exception is the `cause`. Catch
  `SerializationException` instead of the types above. The `Vector2*` and `Vector3*` serializers
  rejected a short array with `ArrayIndexOutOfBoundsException` and ignored extra elements; they
  throw for any size but two or three now, as the `Vector4*`, matrix and quaternion serializers
  already did.
- `JavaUUIDStringSerializer` exposes only the members of `KSerializer`. It decodes the dashed
  string and the 32 hexadecimal digits without dashes. Other text goes to `UUID.fromString`, which
  also accepts some short dashed forms; text it rejects throws a `SerializationException`.
- **Serial names changed.** Every serializer of `surf-api-serialization-api` and of
  `SurfPaperSerializerModule` now has a serial name of the form `surf.api.<area>.<Type>`. A format
  writes a serial name only where it needs one, for example as the class discriminator of
  polymorphic JSON; a value stored under an old name fails to decode, so rewrite such data. The
  names change in two ways:
  - The prefix `surfapi.` became `surf.api.` for `BigDecimalSerializer`,
    `BigDecimalStringSerializer`, `BigIntegerSerializer`, the Sponge types `MatrixNf`,
    `Quaterniond`, `Quaternionf`, `Vector2l`, `Vector4f`, `VectorNf` and `VectorNi`, and the five
    Paper serializers for `BlockData`, `ItemStack`, `Location`, `OfflinePlayer` and `Player`. The
    Paper names are `surf.api.bukkit.<Type>`.
  - A name without an area gained one:

    | Serializer | Old serial name | New serial name |
    |---|---|---|
    | `AdventureBookSerializer` | `surf.api.AdventureBook` | `surf.api.adventure.Book` |
    | `AdventureBossBarSerializer` | `surf.api.AdventureBossBar` | `surf.api.adventure.BossBar` |
    | `AdventureComponentSerializer` | `surf.api.AdventureComponent` | `surf.api.adventure.Component` |
    | `AdventureTextDecorationSerializer` | `net.kyori.adventure.text.format.TextDecoration` | `surf.api.adventure.TextDecoration` |
    | `AdventureShadowColorSerializer` | `surf.api.ShadowColor` | `surf.api.adventure.ShadowColor` |
    | `AdventureTextColorSerializer` | `surf.api.TextColor` | `surf.api.adventure.TextColor` |
    | `AdventureKeySerializer` | `surf.api.Key` | `surf.api.adventure.Key` |
    | `AdventureResourcePackInfoSerializer` | `surf.api.AdventureResourcePackInfo` | `surf.api.adventure.ResourcePackInfo` |
    | `AdventureSoundSerializer` | `surf.api.Sound` | `surf.api.adventure.Sound` |
    | `AdventureSoundStopSerializer` | `surf.api.SoundStop` | `surf.api.adventure.SoundStop` |
    | `AdventureTitleSerializer` | `surf.api.Title` | `surf.api.adventure.Title` |
    | `AdventureTitleSerializer.AdventureTitleTimes` | `surf.api.Title.Times` | `surf.api.adventure.Title.Times` |
    | `BitSetSerializer` | `surf.api.BitSet` | `surf.api.java.bitset.BitSet` |
    | `URISerializer` | `surf.api.JavaURI` | `surf.api.java.uri.URI` |
    | `URLSerializer` | `surf.api.JavaURL` | `surf.api.java.url.URL` |
    | `JavaUUIDSerializer` | `surf.api.UUID` | `surf.api.java.uuid.UUID` |
    | `JavaUUIDLongSerializer` | `surf.api.LongUuid` | `surf.api.java.uuid.LongUuid` |
    | `JavaUUIDStringSerializer` | `surf.api.StringUuid` | `surf.api.java.uuid.StringUuid` |

  The encoded values do not change; `AdventureTextDecorationSerializer` still writes the constant
  name of the decoration.
- `ZonedIdSerializer` is now `ZoneIdSerializer`. Its serial name,
  `surf.api.java.datetime.zone.ZoneId`, is unchanged.
- `BlockDataSerializer` and `ItemStackSerializer` throw a `SerializationException` for a value
  Bukkit rejects, where they threw Bukkit's exception (`IllegalArgumentException` for block data).
  `LocationSerializer` throws a `SerializationException` instead of an `IllegalStateException` for
  an unexpected element index.
- The `surf-api-nats-types` serializers for single-field messages (`UuidSerializer`,
  `ComponentSerializer`, `KeySerializer`, `TextColorSerializer`, `ShadowColorSerializer`,
  `IpAddressSerializer`, `BigIntegerSerializer`, `BigDecimalSerializer` and the Paper
  `ItemStackSerializer`) wrap the surf-api serializers in `ProtoWrapperSerializer`. Their names
  and wire format are unchanged.

### JSON holds byte arrays as Base64

`ItemStackSerializer`, `PublicKeySerializer` (its `encoded` field) and `InetAddressBytesSerializer`
write their bytes to JSON as a Base64 string (standard alphabet, with padding), where they wrote a
list of numbers. Protobuf, CBOR and every other format are unchanged.

```json
// before
[10,0,0,-3]
{"algorithm":"EdDSA","encoded":[48,42,48,5,6,3,...]}
// after
"CgAA/Q=="
{"algorithm":"EdDSA","encoded":"MCowBQYD..."}
```

4.0 reads both forms, so a value that 3.x stored in a database column or a file still decodes and
is written as a string the next time. `InetAddressBytesSerializer` is new in 4.0, so only an
earlier 4.0 build wrote an address as a list. Three things still need attention:

- **Redis:** delete the keys named under "Required step" above. The sync structures compare the
  stored text, so a removal or a membership test does not match an element in the old form.
- **Lookups by the stored text,** such as a database condition or a unique index on the JSON value,
  do not match a row in the old form. Rewrite such rows.
- **Other readers of the JSON,** such as a script or a service that does not use surf-api, have to
  decode Base64.

### Temporary inventories are stored in format version 2

Temporary inventories are new in 4.0, so 3.x stored none. surf-api now compresses the items of a
session together and writes format version 2 into the player's persistent data. It still reads
version 1, which earlier 4.0 builds wrote, so an update needs nothing from you.

An earlier 4.0 build reports version 2 as unknown and leaves it untouched. Before you downgrade to
such a build, let every session end, also one that a crash left in the data of an offline player. A
player whose data still holds an item that surf-api could not restore keeps the entry, and the
earlier build refuses new sessions for that player.

### The `Serializable…` type aliases were removed

`surf-api-serialization-api` and `surf-api-paper-api` declare no `Serializable…` type alias any
more, such as `SerializableKey` or `SerializableUUID`. The serializers and the serializer modules
stay. Write the type itself and state where its serializer comes from:

```kotlin
@Serializable
data class Warp(
    val worldKey: @Contextual Key,
    val id: @Serializable(with = JavaUUIDLongSerializer::class) UUID,
)
```

- `@Contextual` lets the format choose. The format needs a module with an entry for the type, such
  as `SurfSerializerModule.all`, or on Paper `SurfPaperSerializerModule.all`, which includes it. A
  plain `Json` has no entry and fails when it writes or reads the value. `TextDecoration` is the
  exception: it is an enum, so a plain `Json` writes its constant name, as
  `AdventureTextDecorationSerializer` does.
- `@Serializable(with = …)` fixes one form, as the alias did.

With `@Contextual`, the stored form can change wherever the format has another serializer for the
type than the alias named: in the rows marked *different*, and in a format that registers its own
serializer. surf-redis registers `JavaUUIDStringSerializer` for `UUID`, so there `@Contextual UUID`
writes a string where `SerializableUUID` wrote a byte array. To keep reading stored data, name the
alias's serializer in `@Serializable(with = …)`.

The last column compares the alias's serializer with the entry that `SurfSerializerModule.all` and
`SurfPaperSerializerModule.all` hold for the type:

| Removed alias | Type | Serializer of the alias | Module entry |
|---|---|---|---|
| `SerializableBook` | `Book` | `AdventureBookSerializer` | same |
| `SerializableBossBar` | `BossBar` | `AdventureBossBarSerializer` | same |
| `SerializableComponent` | `Component` | `AdventureComponentSerializer` | same |
| `SerializableTextDecoration` | `TextDecoration` | `AdventureTextDecorationSerializer` | same |
| `SerializableShadowColor` | `ShadowColor` | `AdventureShadowColorSerializer` | same |
| `SerializableTextColor` | `TextColor` | `AdventureTextColorSerializer` | same |
| `SerializableKey` | `Key` | `AdventureKeySerializer` | same |
| `SerializableAdventureResourcePackInfo` | `ResourcePackInfo` | `AdventureResourcePackInfoSerializer` | same |
| `SerializableSound` | `Sound` | `AdventureSoundSerializer` | same |
| `SerializableSoundStop` | `SoundStop` | `AdventureSoundStopSerializer` | same |
| `SerializableTitle` | `Title` | `AdventureTitleSerializer` | same |
| `SerializableTitleTimes` | `Title.Times` | `AdventureTitleSerializer.AdventureTitleTimes` | same |
| `SerializableBitSet` | `BitSet` | `BitSetSerializer` | same |
| `SerializablePublicKey` | `PublicKey` | `PublicKeySerializer` | same |
| `SerializableDate` | `Date` | `DateSerializer` | same |
| `SerializableLocalDate` | `LocalDate` | `LocalDateSerializer` | same |
| `SerializableInstant` | `Instant` | `InstantSerializer` | same |
| `SerializableLocalDateTime` | `LocalDateTime` | `LocalDateTimeSerializer` | same |
| `SerializableOffsetDateTime` | `OffsetDateTime` | `OffsetDateTimeSerializer` | same |
| `SerializableZonedDateTime` | `ZonedDateTime` | `ZonedDateTimeSerializer` | same |
| `SerializableLocalTime` | `LocalTime` | `LocalTimeSerializer` | same |
| `SerializableZoneId` | `ZoneId` | `ZoneIdSerializer` | same |
| `SerializableZoneOffset` | `ZoneOffset` | `ZoneOffsetSerializer` | same |
| `SerializableBytesInetAddress` | `InetAddress` | `InetAddressBytesSerializer` | different: `InetAddressSerializer` |
| `SerializableInetAddress` | `InetAddress` | `InetAddressSerializer` | same |
| `SerializableInetSocketAddress` | `InetSocketAddress` | `InetSocketAddressSerializer` | same |
| `SerializableInet4Address` | `Inet4Address` | `Inet4AddressSerializer` | same |
| `SerializableInet6Address` | `Inet6Address` | `Inet6AddressSerializer` | same |
| `SerializableBigDecimal` | `BigDecimal` | `BigDecimalSerializer` | same |
| `SerializableStringBigDecimal` | `BigDecimal` | `BigDecimalStringSerializer` | different: `BigDecimalSerializer` |
| `SerializableBigInteger` | `BigInteger` | `BigIntegerSerializer` | same |
| `SerializableURI` | `URI` | `URISerializer` | same |
| `SerializableURL` | `URL` | `URLSerializer` | same |
| `SerializableLongUUID` | `UUID` | `JavaUUIDLongSerializer` | different: `JavaUUIDSerializer` |
| `SerializableUUID` | `UUID` | `JavaUUIDSerializer` | same |
| `SerializableStringUUID` | `UUID` | `JavaUUIDStringSerializer` | different: `JavaUUIDSerializer` |
| `SerializableMatrix2d` | `Matrix2d` | `SpongeMatrix2dSerializer` | same |
| `SerializableMatrix2f` | `Matrix2f` | `SpongeMatrix2fSerializer` | same |
| `SerializableMatrix3d` | `Matrix3d` | `SpongeMatrix3dSerializer` | same |
| `SerializableMatrix3f` | `Matrix3f` | `SpongeMatrix3fSerializer` | same |
| `SerializableMatrix4d` | `Matrix4d` | `SpongeMatrix4dSerializer` | same |
| `SerializableMatrix4f` | `Matrix4f` | `SpongeMatrix4fSerializer` | same |
| `SerializableMatrixNd` | `MatrixNd` | `SpongeMatrixNdSerializer` | same |
| `SerializableMatrixNf` | `MatrixNf` | `SpongeMatrixNfSerializer` | same |
| `SerializableQuaterniond` | `Quaterniond` | `SpongeQuaterniondSerializer` | same |
| `SerializableQuaternionf` | `Quaternionf` | `SpongeQuaternionfSerializer` | same |
| `SerializableVector2d` | `Vector2d` | `SpongeVector2dSerializer` | same |
| `SerializableVector2f` | `Vector2f` | `SpongeVector2fSerializer` | same |
| `SerializableVector2i` | `Vector2i` | `SpongeVector2iSerializer` | same |
| `SerializableVector2l` | `Vector2l` | `SpongeVector2lSerializer` | same |
| `SerializableVector3d` | `Vector3d` | `SpongeVector3dSerializer` | same |
| `SerializableVector3f` | `Vector3f` | `SpongeVector3fSerializer` | same |
| `SerializableVector3i` | `Vector3i` | `SpongeVector3iSerializer` | same |
| `SerializableVector3l` | `Vector3l` | `SpongeVector3lSerializer` | same |
| `SerializableVector4d` | `Vector4d` | `SpongeVector4dSerializer` | same |
| `SerializableVector4f` | `Vector4f` | `SpongeVector4fSerializer` | same |
| `SerializableVector4i` | `Vector4i` | `SpongeVector4iSerializer` | same |
| `SerializableVector4l` | `Vector4l` | `SpongeVector4lSerializer` | same |
| `SerializableVectorNd` | `VectorNd` | `SpongeVectorNdSerializer` | same |
| `SerializableVectorNf` | `VectorNf` | `SpongeVectorNfSerializer` | same |
| `SerializableVectorNi` | `VectorNi` | `SpongeVectorNiSerializer` | same |
| `SerializableVectorNl` | `VectorNl` | `SpongeVectorNlSerializer` | same |
| `SerializableLocation` | `Location` | `LocationSerializer` | same, in `SurfPaperSerializerModule.all` only |
| `SerializableOfflinePlayer` | `OfflinePlayer` | `OfflinePlayerSerializer` | same, in `SurfPaperSerializerModule.all` only |
| `SerializablePlayer` | `Player` | `PlayerSerializer` | none |

### Reflection proxies replace `SurfReflection` and `@GenerateReflection`

surf-api has one reflection front-end. A `@ReflectionProxy` interface names its target class, and
each abstract method binds one member of it. surf-api implements the interface at runtime as a
hidden class that calls constant method handles; nothing is generated at compile time.

```kotlin
// before
@SurfProxy(qualifiedName = "org.spigotmc.RestartCommand")
interface RestartCommandProxy {
    @Static
    fun restart()
}
val proxy = surfReflection.createProxy<RestartCommandProxy>()

// after
@ReflectionProxy(targetName = "org.spigotmc.RestartCommand")
interface RestartCommandProxy {
    @ReflectedStatic
    @ReflectedMethod
    fun restart()
}
val proxy = reflectionProxy<RestartCommandProxy>() // or inject RestartCommandProxy
```

| Removed | Replacement |
|---|---|
| `SurfReflection`, `createProxy<T>()`, `createProxy(clazz, classLoader)` | `reflectionProxy<T>()`, `ReflectionProxies.get(type)`, or inject the interface: every plugin context registers a lazy bean for each `@ReflectionProxy` interface in the plugin's packages. |
| `@SurfProxy(value)`, `@SurfProxy(qualifiedName = …)` | `@ReflectionProxy(target)`, `@ReflectionProxy(targetName = …)` |
| `@Field(name, Field.Type.GETTER)`, `@Field(name, Field.Type.SETTER)` | `@ReflectedField(name)`, `@ReflectedField(name, FieldAccess.SET)` |
| `@Field(overrideFinal = true)` | Nothing. Writing a `final` field fails when the proxy is created. |
| `@Constructor` | `@ReflectedConstructor` |
| `@Static` | `@ReflectedStatic` next to `@ReflectedMethod` or `@ReflectedField` |
| `@Name("…")` | The `name` of `@ReflectedMethod` or `@ReflectedField` |
| A method without annotation, bound to the method of the same name | `@ReflectedMethod`. Every abstract method needs exactly one of `@ReflectedMethod`, `@ReflectedField` and `@ReflectedConstructor`. |
| `@GenerateReflection`, `generatedReflectionAccessor<T>()`, `GeneratedReflectionAccessors` and the `surf-api-processor` code generation behind them | A `@ReflectionProxy` interface per target class; `companion object : X by reflectionProxy<X>()` keeps static call sites. |
| `@ReflectedMethod`, `@ReflectedField`, `@ReflectedConstructor` in `dev.slne.surf.api.shared.api.reflection` with `target`, `targetName`, `isStatic`, `descriptor`, `type`, `invocation` | The annotations of the same name in `dev.slne.surf.api.reflection`. The target moves to `@ReflectionProxy`, `isStatic` becomes `@ReflectedStatic`, and members are matched by name and parameter types. |
| `@ReflectedVarHandle` | A `@ReflectedField` property that returns a field handle: `IntFieldHandle<R>`, `LongFieldHandle<R>`, `BooleanFieldHandle<R>`, `ObjectFieldHandle<R, T>`, or with `@ReflectedStatic` `StaticIntFieldHandle`, `StaticLongFieldHandle`, `StaticBooleanFieldHandle`, `StaticObjectFieldHandle<T>`. Each operation calls the `VarHandle` access mode of its name (`getVolatile`, `setRelease`, `compareAndSet`, `getAndAdd`, `getAndBitwiseOr`, …); `getAndIncrement`, `addAndGet` and the other numeric shortcuts build on `getAndAdd`. There are no `float`, `double`, `short`, `byte` or `char` handles. |
| `@ConstantIntArgument` and the other constant-argument annotations, `ReflectionInvocationMode`, `ReflectedFieldAccess`, `UnspecifiedReflectionTarget` | Nothing. Read and write the field with `@ReflectedField`, or pass the constant at the call site. |
| `xyz.jpenilla:reflection-remapper` on the Paper compile classpath and the `ReflectionProxyFactory.reflectionProxy<I>()` extension | Nothing; Paper is Mojang-mapped. Declare the dependency yourself if you still use it. |

```kotlin
@ReflectionProxy(ServerGamePacketListenerImpl::class)
interface PacketListenerReflection {
    @ReflectedField("nextChatIndex")
    val nextChatIndex: IntFieldHandle<ServerGamePacketListenerImpl>
}

val index = reflectionProxy<PacketListenerReflection>().nextChatIndex.getAndIncrement(listener)
```

A proxy is created once per interface and validates every method at creation: a member that does
not exist, an ambiguous overload, a `suspend` method, a `final` write, a field handle on a `final`
field or a field handle whose type does not fit the field throws one `ReflectionProxyException`
listing every problem. Calls propagate the member's exceptions
unchanged instead of wrapping them in `ProxyInvocationException`.

The hidden-class invoker infrastructure in `dev.slne.surf.api.common.invoker` was rewritten on the
ClassFile API and is internal (`@InternalSurfApi`) now. `HiddenInvokerUtil`, `InvokerClassData`,
the template-class `InvokerFactory`, `SuspendInvokerSupport` and the `@InternalInvokerApi`
opt-in are removed. There is no public replacement: a library that defined its own invoker
templates generates its own hidden classes or binds its handles with `LambdaMetafactory`.

### Packet handlers replace the packet listeners

The Paper packet listeners follow the model of the event bus now. A handler is a method of a bean
annotated with `@PacketHandler`, or a lambda that a plugin registers through its own
`SurfPaperPacketListeners` bean. Everything lives in `dev.slne.surf.api.paper.nms.listener` and
stays under `@NmsUseWithCaution`. The packet lore API (`SurfPaperPacketApi`) is unchanged.

```kotlin
@Component
@OptIn(NmsUseWithCaution::class)
class RenameGuard(listeners: SurfPaperPacketListeners) {

    private val suggestions = listeners.onServerbound<CommandSuggestionPacket> { event ->
        // runs for every command suggestion request
    }

    @PacketHandler(priority = SurfEventPriority.HIGH)
    fun onRename(event: PacketEvent<RenameItemPacket>) {
        if (event.packet.newName.length > 50) {
            event.isCancelled = true
        }
    }
}
```

- **One parameter, one event.** A handler takes a single `PacketEvent<P>` and returns `Unit`. It
  must not be `suspend` or `@JvmStatic`. `event.packet` is the wrapper, and changes to it reach the
  packet that is passed on. `event.player` is the Bukkit `Player`, or `null` while the connection
  has no player yet. `event.isCancelled` drops the packet after the last handler, and a later
  handler may set it back to `false`.
- **The type argument names the packet and its direction.** `PacketEvent<*>` and
  `PacketEvent<NmsPacket>` fail the plugin's enable with a message that names the method. The
  lambda functions `onServerbound<P>` and `onClientbound<P>` bound `P` to the direction, so
  `onServerbound<SystemChatPacket>` no longer compiles. The 3.x listener
  `NmsServerboundPacketListener<SystemChatPacket>` compiled and never fired.
- **A handler for a type receives its subtypes.** A handler for `NmsServerboundPacket` sees every
  serverbound packet that has a wrapper, and no packet the wrappers leave out.
- **Priorities and cancellation are those of the event bus.** `@PacketHandler(priority,
  ignoreCancelled)` takes a `SurfEventPriority`. Handlers run from `LOWEST` to `MONITOR`, and those
  of equal priority in registration order. Cancelling does not stop the dispatch: later handlers
  with `ignoreCancelled = false`, which is not the default, and every `MONITOR` handler still run.
  `MONITOR` handlers see the final state and must not change the packet; a cancellation they make
  is ignored. The old listeners stopped at the first cancel, and the wrapper listeners ran every
  handler regardless.
- **The player is `null` before the join.** Every handler receives the packets of a connection from
  the moment surf-api attached to it. Until the connection has a player, `event.player` is
  `null`; a handler that needs the player returns early. Packets before that moment, such as the
  handshake, reach no handler.
- **A serverbound handler that throws drops the packet and ends the dispatch.** The failure is
  logged at SEVERE once per handler and packet type. A handler that must not drop a packet catches
  its own exceptions. A throwing clientbound handler is logged and the dispatch continues with the
  packet as that handler left it. An internal failure while a serverbound packet is wrapped or
  unwrapped drops it the same way.
- **Handlers run on the Netty event loop of the connection.** The handlers of one connection run
  one after another and those of different connections in parallel, so their state must be
  thread-safe. A handler must not block, suspend or touch world state. Work for the main or a
  region thread goes through the plugin's `PaperDispatchers`.
- **A handler lives as long as its plugin.** Every plugin context holds a `SurfPaperPacketListeners`
  bean, `surfPaperPacketListeners`, next to `PaperDispatchers`. The `@PacketHandler` beans register
  at the plugin's enable. A lambda registers when `onServerbound` or `onClientbound` is called;
  from a bean constructor, as in `RenameGuard`, that happens while the plugin context loads, before
  the enable hooks run. At its disable, and when its enable fails, surf-api removes the handlers and
  waits for the dispatches that are running before the disable hooks start. A `PacketSubscription`
  removes one lambda earlier through `close()`. An invalid handler fails the plugin's enable.
- **Plugins register no raw `net.minecraft` handlers.** `RawPacketEvent` is `@InternalSurfApi`, and
  a plugin bean with such a handler fails the plugin's enable. A plugin that needs a feature on the
  packet level asks for a function in surf-api, which handles the raw packets and changes with each
  Minecraft version. Wrapper handlers stay available for logic that is too internal for such a
  function.

| Removed | Replacement |
|---|---|
| `NmsPacketListener`, `NmsServerboundPacketListener` and `NmsClientboundPacketListener` (`dev.slne.surf.api.paper.api.nms.listener`), `SurfPaperNmsBridge.register…PacketListener` and `unregister…PacketListener` | A `@PacketHandler` method taking `PacketEvent<P>`, or `onServerbound<P> { }` and `onClientbound<P> { }` on the injected `SurfPaperPacketListeners`. The wrapper packets keep their package. |
| `SurfPaperPacketListenerApi`, `PacketListener`, `@ServerboundListener` and `@ClientboundListener` (under `dev.slne.surf.api.paper.packet.listener`) | Raw `net.minecraft` listeners are internal to surf-api. A plugin uses a wrapper handler, or asks for a bridge function. |
| `PacketListenerResult` | `event.isCancelled = true`. A handler that returned `CONTINUE` returns nothing. |

The ABI dump of `surf-api-paper-api` loses these declarations, all but `PacketListenerResult` under
`@NmsUseWithCaution`:

- `NmsClientboundPacketListener` (`handleClientboundPacket`, `handleEarlyClientboundPacket`),
  `NmsPacketListener` and `NmsServerboundPacketListener` (`handleServerboundPacket`,
  `handleEarlyServerboundPacket`)
- `SurfPaperNmsBridge` (`registerClientboundPacketListener`, `registerServerboundPacketListener`,
  `unregisterClientboundPacketListener`, `unregisterServerboundPacketListener`)
- `SurfPaperPacketListenerApi` (`registerListeners`, `unregisterListeners`, `Companion`) with
  `SurfPaperPacketListenerApi$Companion`
- `PacketListener`
- `PacketListenerResult` (`CANCEL`, `CONTINUE`, `combine`, `getEntries`, `valueOf`, `values`)
- `ClientboundListener` and `ServerboundListener`

It gains `PacketEvent`, `PacketHandler`, `PacketSubscription` and `SurfPaperPacketListeners` with
`onClientbound` and `onServerbound`.

The packet lore API keeps its signatures. surf-api removes a plugin's lore handlers when the plugin
is disabled and when its load fails.

### Java consumers are no longer supported

surf-api 4.0 targets Kotlin consumers built with Gradle. Java plugins and Java sources in a plugin
are not supported, and the api no longer generates declarations whose only purpose is calling it
from Java. Kotlin source compiles unchanged; the Kotlin call resolves to the same declaration.

- **`@JvmStatic` bridges removed:** `ConfigHandles.open`, `ConfigFormat.ofPath`,
  `EnvironmentVariables.from` (both overloads), `ConfigMigrations.builder` and `none`,
  `SurfComponentBuilder.builder`, `ReflectionProxies.get`, `SurfCommandUtil.createException`,
  `failWithMessage` and `failWithBuilder`, and the Minestom implementation's
  `CommandAPIHook.reportUnknown`. Call them through the companion or the `object`, as Kotlin always
  did.
- **`@JvmOverloads` removed:** `ConfigHandles.open`, `RandomSelector.fromFlow`, `fromIterable` and
  both `fromWeightedIterable` factories, and the constructors of `SurfMessageBundle`,
  `ManualPlaceholderExpansion` and `RedisCodecException`. Default arguments still work from Kotlin.
- **`ConfigHandles.open` picks the format from the extension.** Its `format` parameter is
  `ConfigFormat?` and defaults to `null`: `.json` opens as JSON, every other extension as YAML. A
  `.json` file opened without a format was read as YAML before.
- **Generated NATS enums:** the `forNumber` function of an enum that the surf-nats Gradle plugin
  generates is no longer `@JvmStatic`. Kotlin calls `Enum.forNumber(n)` as before.
- **Java API sources became Kotlin.** `UUIDCodec.INSTANCE` lives in the companion of `UUIDCodec`;
  Kotlin calls compile unchanged.
- **`@SurfConfig.versionKey` defaults to empty.** Empty leaves the key to a `ConfigMigrations<C>`
  bean, or to `_config_version`. A version key declared both in `@SurfConfig` and in the bean's
  builder now fails the plugin's start instead of letting the bean win.

`@JvmField` constants and `@file:JvmName` facades stay where they shape the bytecode, for example
the registry-key fields and the `UtilBukkit` facade.

### Dialogs

Dialog builders got a DSL marker, a single set of lowercase factories and a `searchDialog` that no
longer runs the search on Escape. The rows are grouped by platform.

**Paper**

- **`@SurfDialogDsl` marks every builder.** A block nested in a dialog builder can no longer call
  the members of an enclosing builder: `base { type { } }`, `body { input { } }` and
  `action { label { } }` fail to compile (`can't be called in this context by implicit receiver`).
  Move the call out of the inner block. The receiver of `dialog { }` and `noticeDialog { }` carries
  the marker too, so `type { }` inside `base { }` no longer resolves to
  `DialogRegistryEntry.Builder.type`.
- **Only lowercase factories remain.** Removed: `Dialog { }`, `DialogBase { }`, `DialogBody { }`,
  `DialogInput { }`, `DialogType { }`, `DialogAction { }` and `ActionButton { }`. Use `dialog { }`,
  `dialogBase { }`, `dialogBody { }`, `dialogInput { }`, `dialogType { }`, `dialogAction { }` and
  `actionButton { }`.
- **`dialogBody { }` and `dialogInput { }` return `List`,** not `MutableList`. Copy the result with
  `toMutableList()` to change it.
- **The nested input builders are named like Minestom's.** `DialogInputBuilder.TextDialogInput`,
  `BooleanDialogInput`, `NumberRangeDialogInput` and `SingleOptionDialogInput` became
  `TextInputBuilder`, `BooleanInputBuilder`, `NumberRangeInputBuilder` and
  `SingleOptionInputBuilder`. Blocks are unchanged; only a signature that names the type changes.
- **`searchDialog` wires its buttons the other way round and closes with Escape by default.** The
  search button is the confirmation's `yes` button and the cancel button its `no` button, which the
  client runs on Escape, so Escape runs `onClose` instead of `onSearch`. `canCloseWithEscape`
  defaults to `true` (it was `false`). `searchInput`, `searchButton` and `cancelButton` default to
  `{ }`, and the `searchButton` and `cancelButton` blocks now start from the default label and
  tooltip ("Suchen" and "Abbrechen"); a block that set only `tooltip` used to leave the label
  empty. The new `callbackOptions: ClickCallback.Options` parameter sets the use count and lifetime
  of both buttons' callbacks and defaults to unlimited uses; the callbacks used to be single-use,
  so a dialog that was shown a second time stopped answering. Every viewer of one `Dialog` shares
  the use count of its callbacks.
- **`SearchDialogAction` and `SearchInput` are plain classes with internal constructors.** They are
  only built by `searchDialog`; their constructors, `copy`, `componentN`, `equals`, `hashCode` and
  `toString` are gone. The properties are still assignable inside the `searchButton`,
  `cancelButton` and `searchInput` blocks.
- **`callback` and `playerCallback` take `ClickCallback.Options`** as a first parameter that
  defaults to the standard options (one use, twelve hours), so `callback { }` and
  `playerCallback { }` compile unchanged. A handler passed as a plain argument, `callback(handler)`,
  becomes `callback(callback = handler)`. `customClick` and `customPlayerClick` take the same
  non-null `options` with that default; passing `options = null` no longer compiles, so omit
  the argument.
- **`paginatedDialog` takes `itemLabel` and `onItemClick` instead of `itemBuilder`.**
  `itemBuilder = { entry -> label to dialog }` becomes `itemLabel = { entry -> text(entry.name) }`
  and `onItemClick = { player, entry -> player.showDialog(dialog) }`. The dialog opens when the
  button is pressed, so it is no longer built for every item of a page.
- **The cursor types are removed:** `CursorDialogQuery`, `CursorResult` and `CursorState`. No
  surf-api function used them.

**Minestom**

- **`@SurfDialogDsl` marks every builder.** A block nested in a dialog builder can no longer call
  the members of an enclosing builder: `base { type { } }`, `body { input { } }` and
  `action { label { } }` fail to compile, because the implicit outer receiver is no longer
  available. Move the call out of the inner block. The marker is in
  `dev.slne.surf.api.minestom.dialog.builder`.
- **`dialogBody { }` and `dialogInput { }` return `List`,** not `MutableList`. Copy the result with
  `toMutableList()` to change it.
- **`searchDialog` wires its buttons the other way round and closes with Escape by default.** The
  search button is the confirmation's `yes` button and the cancel button its `no` button, which the
  client runs on Escape, so Escape runs `onClose` instead of `onSearch`. `canCloseWithEscape`
  defaults to `true` (it was `false`). `searchInput`, `searchButton` and `cancelButton` default to
  `{ }`, and the `searchButton` and `cancelButton` blocks now start from the default label and
  tooltip ("Suchen" and "Abbrechen"); a block that set only `tooltip` used to leave the label
  empty. The new `callbackOptions: DialogCallbackOptions` parameter sets the use count and
  lifetime of both buttons' callbacks and defaults to unlimited uses; the callbacks used to be
  single-use, so a dialog that was shown a second time stopped answering and trapped a player who
  could not close it with Escape. Every viewer of one `Dialog` shares the use count of its
  callbacks.
- **`SearchDialogAction` and `SearchInput` are plain classes with internal constructors.** They
  are only built by `searchDialog`; their constructors, `copy`, `componentN`, `equals`, `hashCode`
  and `toString` are gone. The properties are still assignable inside the `searchButton`,
  `cancelButton` and `searchInput` blocks.
- **`DialogCallbackContext` is a plain class with an internal constructor.** Only `DialogCallbacks`
  creates it; its constructor, `copy`, `componentN`, `equals`, `hashCode` and `toString` are gone.
  Read `context.player` and `context.payload` instead of destructuring it.

### Minestom mannequin NPCs are a surf interface

`MannequinNpc` was a StomNPCs entity class, so StomNPCs 0.1.3 was part of surf-api's ABI. It is an
interface now, and the StomNPCs implementation sits in `surf-api-minestom-npc-impl`, which no API
type exposes. `surf-api-minestom` no longer puts StomNPCs on a plugin's compile class path; code
that used a StomNPCs type directly declares `codes.bed.minestom:npc` itself.

- **`MannequinNpc` is an interface** with `id`, `entity`, `updateHologram(hologram)`,
  `getEquipment(slot)`, `setEquipment(slot, item)` and `remove()`. It no longer extends `Entity`,
  `AbstractNpcEntity` or `EquipmentHandler`. Reach the Minestom entity through `npc.entity` for
  `teleport`, `setInstance`, `position`, `instance`, `entityType` and `entityMeta`. `npc.uuid` is
  `npc.id`, which equals `npc.entity.uuid`.
- **`updateDisplayName(text)` is `updateHologram(text)`.**
- **The public constructor is gone,** with its `$default` synthetic. It built an NPC that was not
  registered with StomNPCs and not spawned. `mannequinNpc(name, instance, position) { }` is the only
  way to create one. `MannequinNpcBuilder.spawn` is internal.
- **`MannequinNpc.displayName`, the internal name, and `kind` are gone.** The name you pass to
  `mannequinNpc` is only used by StomNPCs.
- **The builder renames `displayName` and `displayNameOffset`.** `displayName` was the hologram
  text, so it is `hologram`; `displayNameOffset` is `hologramOffset`. `profile`, `scale`,
  `description`, `setEquipment` and `onInteract` keep their names.
- **`onInteract` takes a `MannequinInteraction`,** not StomNPCs' `NpcInteraction`. It has `npc`
  (a `MannequinNpc`, where the old `npc` was a StomNPCs `Npc`), `player`, `hand` and `type`; `type`
  is a `MannequinInteractionType` (`RIGHT_CLICK` or `LEFT_CLICK`) instead of `NpcInteractionType`.
  Only surf-api creates a `MannequinInteraction`. A lambda that only reads `interaction.player`
  compiles unchanged.
- **`mannequinNpc` and `buildInstance` are regular functions,** no longer `inline`. Recompile; the
  calls are unchanged, except that a bare `return` inside the block now needs a label
  (`return@mannequinNpc`, `return@buildInstance`). `mannequinNpc` throws `IllegalStateException`
  when the server did not install the NPC feature (`withNpc()`).
- **`Entity.displayName` is `Entity.nameComponent`.** The extension in
  `dev.slne.surf.api.minestom.extension` was hidden by `Player.getDisplayName()` whenever the static
  type was `Player`. Replace the import `…extension.displayName` with `…extension.nameComponent`
  and every `entity.displayName` that meant the extension with `entity.nameComponent`.

The ABI dump of `surf-api-minestom-api` loses `MannequinNpc` as a class (its superclass
`AbstractNpcEntity`, the `Companion`, both constructors, `getDisplayName`, `getKind` and
`updateDisplayName`), `MannequinNpcBuilder.getDisplayName`, `setDisplayName`,
`getDisplayNameOffset`, `setDisplayNameOffset` and `spawn`, and `EntityKt.getDisplayName`. It gains
the `MannequinNpc` interface, `MannequinInteraction` (without a public constructor),
`MannequinInteractionType`, `MannequinNpcBuilder.getHologram`, `setHologram`, `getHologramOffset`,
`setHologramOffset` and `EntityKt.getNameComponent`.

### Remote signed messages carry their sender and an opaque codec

`RemoteSignedMessage` and `RemoteChatSender` were two data classes that a caller kept consistent and
copied field by field between servers, so a field added later was dropped without a sign.
`RemoteSignedMessage` now carries its sender, and its bytes are the only form that leaves a server.

- **`RemoteSignedMessage.sender` is a `RemoteChatSender`,** not a `UUID`. Read the sender's UUID
  with `message.sender.uuid`.
- **Both are plain classes with `@InternalSurfApi` constructors.** Their public constructors,
  `copy` and `componentN` are gone; `equals`, `hashCode` and `toString` stay. Only
  `captureSignedMessage` and `decode` create them.
- **`encode()` and `RemoteSignedMessage.decode(bytes)` replace your own field mappings.** `encode()`
  returns a `ByteArray` that `decode` turns back into an equal message, with the sender, the chat
  session and every signature. Do not read or write the bytes yourself. They start with a format
  version, and `decode` throws `IllegalArgumentException` for bytes of another version, for bytes
  that end early and for bytes that continue after the message, so run the same surf-api version on
  every server that exchanges them.
- **`sendRemoteSignedMessage(message, boundName)` has no `sender` parameter,** on
  `ChatSessionHolder` and on `Player`. The sender is `message.sender`.
- **`captureSignedMessage` fills the sender** with the player's UUID and name and their current
  chat session.

The recipe that surf-chat follows has three steps. The server of the sender captures the message
and encodes it, any transport (NATS, Redis, a proxy) carries the bytes, and each receiving server
decodes them and sends the message to its players:

```kotlin
// Capture on the server of the sender, in a listener of AsyncPlayerChatEvent.
val captured = event.player.captureSignedMessage(event.signedMessage, rendered) ?: return
transport.publish(captured.encode())

// Forward: the transport hands the bytes to every other server.

// Send on the receiving server.
val message = RemoteSignedMessage.decode(bytes)

for (player in ConnectionManager.onlinePlayers) {
    player.sendRemoteSignedMessage(message, boundName)
}
```

`captureSignedMessage` returns `null` when the server does not run signed chat or the message did
not come from a client. There is nothing to forward as a signed message in that case.

The ABI dump of `surf-api-minestom-api` loses the public constructors of `RemoteChatSender` and
`RemoteSignedMessage`, their `componentN`, `copy` and `copy$default`,
`RemoteSignedMessage.getSender` returning a `UUID`,
`ChatSessionHolder.sendRemoteSignedMessage (RemoteChatSender, RemoteSignedMessage, Component)` and
`ChatSessionHolderKt.sendRemoteSignedMessage (Player, RemoteChatSender, RemoteSignedMessage,
Component)`. It gains `RemoteSignedMessage.getSender` returning a `RemoteChatSender`,
`RemoteSignedMessage.encode`, `RemoteSignedMessage.Companion` with `decode`, and the two shorter
`sendRemoteSignedMessage` signatures.

## 21. Checklist for a downstream repository

1. Replace or drop any coordinate from sections 3 and 4; the others keep working.
2. Rewrite the moved package prefixes (section 6), `core.util` → `common.util` and the rest. This
   touches the most files, and `logger()` accounts for most of them. No build file changes.
3. Remove every fastutil type and every `to*` bridge helper (section 7). Compile.
4. Check your `@ConfigSerializable` classes for fastutil-typed fields (section 7).
5. If you resolve an implementation class at runtime through an `-api` aggregate, add the matching
   `-impl` coordinate (section 2).
6. Rewrite every inventory import that names one of the types in section 12; the other
   inventory imports are unchanged.
7. Replace every companion call, `INSTANCE` and `instance` read of a surf-api type with an injected
   constructor parameter (section 8). The compiler lists them all.
8. If you published an implementation of a surf-api interface with `@AutoService`, make it a bean
   (section 8).
9. Turn every `SurfComponent` into a Spring bean, its phases into `SurfLifecycle` hooks and its
   conditions into Spring conditions (section 9). This is the largest item on the list.
10. Delete your plugin's main class or reduce it to an empty subclass of the platform base class,
    and move its lifecycle code into beans (section 15). Declare surf plugin dependencies with
    `surfPluginDependency` and export shared beans through `@PluginApi`.
11. Replace mccoroutine: inject `CoroutineScope`, and on Paper `PaperDispatchers`. Run work on an
    entity with `withEntity` or `entity(entity)`, and work on a chunk with `region(…)` (section 16).
12. Replace every `SpongeYmlConfigClass` / `SpongeJsonConfigClass` companion and `SurfConfigApi` call
    with `@SurfConfig` or `ConfigHandles.open`, following the recipes in section 17, and turn
    every registered serializer into a `@SurfConfigSerializer` class (recipe 6).
13. Remove your own listener and command registration for beans that surf-api registers
    (section 17), and consider turning hand-built PlaceholderAPI expansions into
    `@PlaceholderExpansion` classes. Search for `listen<` and for `register()` calls on a
    `SingleListener`, and pass the plugin (section 17).
14. Search for `dev.slne.surf.api.paper.scoreboard` and `net.megavex`, and move scoreboards to the
    sidebar API (section 18).
15. Remove any bundled Spring from your plugin jar, and declare DataFixerUpper, Reactor Netty,
    Netty, Ktor or OkHttp yourself where you used them through surf-api (sections 15 and 19). Replace dependencies
    on `-all` coordinates with the plain artifact.
16. Replace every surf-nats, surf-redis, surf-database-r2dbc and surf-microservice coordinate and
    plugin id, delete every `withSurfDatabaseR2dbc(…)` call, replace `withSurfRedis(version,
    relocation)` with `withSurfRedis()`, and remove the surf-redis and surf-nats plugin
    dependencies and jars from the servers; surf-api copies their config on first start
    (section 13). Item 24 covers the data of the database.
17. Turn every microservice into a Spring Boot application that keeps its 3.x name, and declare a
    `NatsClient` bean if its old client name differs from that name (section 14). If a service
    relied on Exposed's implicit retries, call `retryingTransaction` or restore them in a
    `SurfDatabaseConfigurer`.
18. Add `surf-api-standalone-testing` to the test runtime of modules whose tests use surf-api's
    beans (section 13).
19. Convert Java sources in your plugin to Kotlin; Java consumers are no longer supported
    (section 20).
20. Replace every `dev.slne.surf.database.libs.org.jetbrains.exposed` import with
    `org.jetbrains.exposed`, and give plugin tests that run without a server the libraries
    surf-api now only compiles against (section 19).
21. Turn every `@SurfProxy` and `@GenerateReflection` interface into a `@ReflectionProxy`
    interface and replace `createProxy` and `generatedReflectionAccessor` with
    `reflectionProxy<T>()` or injection (section 20).
22. Run `./gradlew check` and replace every internal API use that `checkInternalApiUsage` reports;
    pass your own internal markers to `withApiValidation(...)` (section 15).
23. Run Paper servers on Minecraft 26.1 or newer (section 3), and Velocity proxies on Velocity-CTD
    (section 19).
24. Before the first start of 4.0 against an existing database, work through the persisted-data
    steps of section 14: back up, convert the time columns that an older surf-database-r2dbc wrote
    in a session zone other than UTC, create the missing PostgreSQL `updated_at` triggers, decide
    between `READ COMMITTED` and `READ UNCOMMITTED`, and check long transactions against the 10 s
    lock timeout. Section 14 links the README with the SQL.
25. Declare the repositories your build resolves from, in the settings or the project; the surf
    Gradle plugins add none (section 15).
26. Optional, while you rewrite a module anyway: look at membership checks on hot paths, such as an
    event or packet handler that asks Redis, a database or another server whether a key exists.
    Measure the lookup first. Often a short-lived exact negative cache is the simpler fix: a lookup
    whose "not found" is not cached repeats the remote call every time. A Bloom filter pays off
    only when most answers are "no", the set is large and a false "maybe" costs nothing but the
    lookup it would have made anyway. It cannot remove entries, so it fits sets that only grow or
    can be rebuilt. Guava's `BloomFilter` is on the classpath on every platform but lives in one
    JVM; for a set that several servers share, use Redisson's `RBloomFilter` through
    `RedisApi.redisson`.
27. On Minestom, search for `MannequinNpc`, `mannequinNpc` and the `…extension.displayName` import:
    use `npc.entity`, `hologram`, `hologramOffset`, `MannequinInteraction` and `nameComponent`
    (section 20).
28. On Paper, replace every packet listener with a `@PacketHandler` method or a lambda on the
    injected `SurfPaperPacketListeners`, and guard the `null` player of a packet that arrives
    before the join (section 20).
29. On Paper, search for `dev.slne.surf.api.paper.event.common` and replace every use with
    surf-core's events: surf-api declares no event in this package any more (section 20).
30. Replace every `Serializable…` type alias, such as `SerializableUUID`, with the type and
    `@Contextual` or `@Serializable(with = …)` (section 20).
