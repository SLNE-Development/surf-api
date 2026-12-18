# Building a runnable surf Minestom server

Sources:
`tooling/gradle-plugin/src/main/kotlin/dev/slne/surf/api/gradle/platform/minestom/server/`,
`platform/minestom/impl/src/main/kotlin/dev/slne/surf/api/minestom/server/`,
`platform/minestom/bootstrap-impl/src/main/java/dev/slne/surf/api/minestom/server/bootstrap/` and
`local/minestom-example/`.

## The Gradle plugin

```kotlin
plugins {
    id("dev.slne.surf.api.gradle.minestom-server") version "4.0.0"
}

surfMinestomServerApi {
    mainClass("dev.slne.example.lobby.MainKt")

    withSignedChat()
    withLuckPerms()
    withConsole()
    withPlugins()

    pluginDependencies {
        register("surf-core-minestom")
    }
}
```

`mainClass(...)` is not enforced: without it the plugin only logs
`"No main class set for the Minestom server <path>; call mainClass(...) in surfMinestomServerApi { }"`.
It is written both into the `application` plugin's `mainClass` and into the jar manifest's
`Main-Class`.

On top of the common `CommonSurfPlugin` setup (see
`surf-api-paper/references/project-setup.md`), this plugin applies
`org.gradle.application` and `xyz.jpenilla.gremlin-gradle`, and adds `net.minestom:minestom` at
`implementation` plus `log4j-core` and `log4j-slf4j2-impl` at `runtimeOnly`. It adds no repository:
the project declares the repositories itself (see `surf-api-paper/references/project-setup.md`);
Minestom comes from Maven Central. The surf dependency is `surf-api-minestom-server` at
**`implementation`** (not `compileOnly` as for a plugin), and `surf-api-minestom-bootstrap-impl` is
added too. The server jar therefore carries Spring, so this plugin generates no plugin class and
runs neither `checkSurfPluginClasses` nor `checkNoBundledSpring`. Of Netty, `surf-api-minestom-impl`
ships only `netty-buffer` and `netty-common` at runtime; a server that needs another Netty module
declares it.

The shadow jar gets `duplicatesStrategy = INCLUDE`, `Multi-Release: true` and the registry merge
(`dev.slne.surf.api.gradle.util.mergeRegistryFiles`, shared with the microservice plugin):

- `META-INF/services/**` and `META-INF/spring/*.imports` are merged line by line
- `META-INF/spring.factories` and `META-INF/spring/aot.factories` are merged per key, values joined
  with `,`
- `META-INF/spring.handlers` and `META-INF/spring.schemas` keep the first value of each key
- the Log4j plugin caches (`Log4j2Plugins.dat`) of log4j-core and its add-ons are combined by
  `Log4j2PluginsCacheFileTransformer`; with only one of them, log4j finds no configuration and logs
  nothing

## Features

`MinestomServerFeature` (`MinestomServerSurfExtension.kt`) is the complete list, with the module it
lives in, the delegate agent it needs and the mixin configuration it ships:

| Enum constant | `withXxx()` | Module | Agent / mixin config |
| --- | --- | --- | --- |
| `SIGNED_CHAT` | `withSignedChat()` | `surf-api-minestom-signed-chat-impl` | - |
| `LUCKPERMS` | `withLuckPerms()` | `surf-api-minestom-luckperms-impl` | agent `me.lucko.luckperms.minestom.dependencies.LuckPermsAgent` |
| `SPARK` | `withSpark()` | `surf-api-minestom-spark-impl` | - |
| `NPC` | `withNpc()` | `surf-api-minestom-npc-impl` | mixin `mixins.surf-api-minestom-server-npc.json` |
| `PLAYER_VISIBILITY` | `withPlayerVisibility()` | `surf-api-minestom-player-visibility-impl` | - |
| `CONSOLE` | `withConsole()` | `surf-api-minestom-console-impl` | agent `dev.slne.surf.api.minestom.server.console.ConsoleShutdownAgent` |
| `PLUGINS` | `withPlugins()` | `surf-api-minestom-plugins-impl` | - |

**Two steps, and they are easy to mix up.** `withXxx()` in `surfMinestomServerApi { }` (Gradle) only
puts the feature's module on the class path. Installing it at runtime is a separate
`withXxx(...)` call inside `surfMinestomServer { }` (Kotlin), which each feature module ships as an
extension on `SurfMinestomServerBuilder`. Both are needed. `withAllFeatures()` covers the Gradle
side for every feature at once.

The runtime installers, with their configuration blocks:

```kotlin
surfMinestomServer {
    withSignedChat()                 // SignedChatFeatureBuilder
    withLuckPerms()                  // LuckPermsFeatureBuilder
    withSpark()                      // SparkFeatureBuilder
    withNpc()                        // no settings
    withPlayerVisibility { maxVisible = 10; activateAt = 15; deactivateBelow = 8 }
    withConsole()                    // ConsoleFeatureBuilder: threadName, onInterrupt
    withPlugins()                    // PluginsFeatureBuilder, below
}
```

`PluginsFeatureBuilder` has `loadClassPathPlugins` (default `true`, so plugin modules shaded into
the same jar are loaded as well) and `requireAll` (default `false`). It has no directory setting:
the plugins directory is the `surf.minestom.plugins` system property, else `plugins`, and the
bootstrap, surf-api and every feature resolve it the same way. surf-api keeps its own data folder,
`surf-api`, in it and reads its Redis and NATS configuration from there. The LuckPerms and spark
data folders default to `luckperms` and `spark` in it as well, and `dataDirectory` in their blocks
moves them.

`onInterrupt` of `ConsoleFeatureBuilder` replaces what happens when the console asks the server to
stop (Ctrl+C or Ctrl+D on an empty line of a terminal, or the line `stop` while no command of that
name is registered; input that ends without a terminal does not ask); `onShutdown` of
`surfMinestomServer { }` adds a hook that runs after the stop.

The console is PaperMC's pearl (`PearlConsole`): JLine line editing with history and keypad
bindings on a terminal, plain lines without one (a hosting panel, `-Dterminal.jline=false`).
Commands run through `MinecraftServer.getCommandManager()` as the console sender.

Writing a feature of your own: implement `SurfMinestomFeature` (`id`, `loadPriority`, `load`,
`enable`, `disable`) and `install(...)` it. Features load by ascending `loadPriority` (ties in
installation order), enable in that order, disable in reverse.

## `surfMinestomServer { }`

`SurfMinestomServerBuilder` also carries the server-wide settings:

| Member | What it does |
| --- | --- |
| `eventNodeName` | name of the api's event node, a child of the global handler. Default `"surf-api-minestom"` |
| `maxPlayers` | `Int?`; `null` means unlimited. Enforced through `AsyncPlayerCountEvent` |
| `recommendedServerProperties` | default `true`: sets `minestom.keep-alive-delay` to 2s (needs the surf bootstrap to make the property writable) and turns packet compression off, for a server behind a proxy |
| `listeners(vararg EventRegistrar)` | registers listener groups on the api's node |
| `permissions(provider)` | a `PermissionProvider`, e.g. for command requirements; takes precedence over one a feature installed |
| `disableEntityTicking(vararg EntityType)` | stops those entities ticking. Needs the surf Mixin agent; rejects `EntityType.PLAYER`; entity schedulers keep running |
| `playerFactory(factory)` | creates every player; default `::SurfMinestomPlayer`. While the api runs, Minestom's own `setPlayerProvider` is rejected |
| `withConfigurationPhase { }` | replaces Minestom's configuration phase with the ordered, editable one |
| `onShutdown { }` | runs after Minestom stopped and features and plugins are disabled |
| `install(feature)` / `isInstalled(id)` | the raw feature calls |

The returned `SurfMinestomServer` has `eventNode`, `features`, `feature(id)` and three ways to stop:

- `shutdown()` - disables features and the api only. Runs automatically when Minestom stops.
- `stop()` - stops Minestom, which shuts the api down, then runs the `onShutdown` actions. Blocks,
  so calling it from a tick thread (e.g. straight out of a command executor) throws
  `IllegalStateException`. The process keeps running afterwards.
- `exit(status = 0)` - does `stop()` plus log flush plus JVM exit, on a new non-daemon thread named
  `surf-minestom-exit`, so it is safe from any thread including a tick thread and the console.

A server's `main` keeps the returned instance and passes it on; beans inject `SurfMinestomServer`
from surf-api's root Spring context. `SurfMinestomServer.instance` is `@InternalSurfApi`.

`exitFlushingLogs(status)` (`platform/minestom/impl/.../server/Exit.kt`) is the blocking form the
console feature uses by default.

## The configuration phase

`withConfigurationPhase { }` replaces Minestom's configuration phase with an ordered list of steps
that can each be replaced, removed or surrounded. `ConfigurationTasks` holds the ids in the order
vanilla runs them: `PLAYER_COUNT`, `BRAND`, `CONFIGURATION_EVENT`, `SPAWN_LOCATION`,
`ENABLED_FEATURES`, `SYNCHRONIZE_REGISTRIES`, `AWAIT_SETTINGS`, `RESOURCE_PACK`, `JOIN_WORLD`.

```kotlin
withConfigurationPhase {
    codeOfConduct { player -> "Hello ${player.username}! Please be nice." }
    replace(ConfigurationTasks.RESOURCE_PACK) { context -> myPacks.sendAndWait(context.player) }
    after(ConfigurationTasks.AWAIT_SETTINGS, ConfigurationTaskId("load_profile")) { context ->
        profiles.load(context.player.uuid)
    }
}
```

`replace(id, task)` and `remove(id)` require the step to exist; `before`/`after` take an anchor plus
a new `ConfigurationTaskId`. Steps run on the player's virtual configuration thread, so they may
block. `ConfigurationTask.run` is a `@Blocking`, non-suspending function: a step cannot call a
`suspend` function directly. `ids` is the current order.

## The bootstrap agent

`SurfMinestomBootstrap` (`platform/minestom/bootstrap-impl/.../SurfMinestomBootstrap.java`) is the
jar's `Launcher-Agent-Class`. In order it:

1. makes `minestom.keep-alive-delay` writable at runtime, and turns Minestom's own
   `minestom.shutdown-on-signal` hook off unless it was set with `-D` - the surf api stops the
   server from its own hook, which also runs the shutdown actions.
2. sets `surf.minestom.server-jar` to the jar path, so an agent loaded from a downloaded library
   still finds the server jar's manifest.
3. reads `dependencies.txt` from the jar root - the gremlin dependency set - downloads those
   libraries into `libraries/` on the first start and appends them to the system class path before
   `main` runs. `-Dsurf.minestom.libraries=<dir>` overrides the directory.
4. appends the plugins named in `Surf-Plugin-Dependencies` to the system class path
   (`ServerPlugins`).
5. calls the delegate agents listed in `Surf-Delegate-Agent-Classes`, in order.

Manifest attributes the Gradle plugin writes:

| Attribute | Contents |
| --- | --- |
| `Main-Class` | `mainClass(...)` |
| `Launcher-Agent-Class` | `dev.slne.surf.api.minestom.server.bootstrap.SurfMinestomBootstrap` |
| `Surf-Delegate-Agent-Classes` | `SurfMixinAgent` first, then each installed feature's `agentClass` |
| `Surf-Mixin-Configs` | `mixins.surf-api-minestom-server.json`, then each feature's config, then the project's |
| `Surf-Plugin-Dependencies` | the enabled `pluginDependencies`, optional ones suffixed `?` |
| `Multi-Release` | `true` |

`SurfMixinAgent` must be first: its transformer has to exist before any other agent loads a Minestom
class.

## Mixins

The api's own configuration is `mixins.surf-api-minestom-server.json`
(`platform/minestom/impl/src/main/resources/`): package
`dev.slne.surf.api.minestom.server.mixin`, `compatibilityLevel` `JAVA_25`, `required: true`,
`defaultRequire: 1`, with `CommandManagerMixin`, `ConnectionManagerMixin`, `EntityTickMixin`,
`EntityTrackerEntryMixin`, `EntityTrackerMixin`, `LightingChunkSkylightMixin` and `ServerMixin`.
The NPC feature ships `mixins.surf-api-minestom-server-npc.json`.

`SurfMixinAgent` (`platform/minestom/impl/src/main/java/.../impl/mixin/SurfMixinAgent.java`) reads
the configurations out of `Surf-Mixin-Configs` and additionally applies surf's *compatibility*
configurations - such as `mixins.surf-api-minestom-server-miniplaceholders.json` - on its own, for
every library whose marker class is on the system class path. Those need no manifest entry, and
their injections are not required, so a library version that no longer needs the fix is simply left
untransformed. A manifest listing no configuration at all fails the installation, as does a
required mixin whose target class was already loaded; a transformation that fails later leaves the
class untransformed and is reported by `failedTransformations()`. Mixin is installed once per JVM.

To add mixins of your own:

```kotlin
surfMinestomServerApi {
    mixinConfig("mixins.surf-lobby.json")
}
```

Every mixin configuration needs its own mixin package. **Mixin is installed by the bootstrap**, so
the server must not bootstrap it itself. A server that runs without the Mixin agent fails
`surfMinestomServer` (tests excepted), and `disableEntityTicking` silently does nothing.

## What is shaded and what is downloaded

`libraryMode` is a `MinestomLibraryMode` and defaults to `DOWNLOAD_THIRD_PARTY`. Unless it is
`SHADE_ALL`, the server jar keeps only:

- the project's own modules and any project dependency
- `surf-api-minestom-bootstrap-impl`, `xyz.jpenilla:gremlin-runtime` and `org.jspecify:jspecify`
  (`BOOTSTRAP_MODULES` - what the bootstrap needs before anything is downloaded)
- the whole resolved closure of the `shaded` configuration
- every `dev.slne.surf*` module, unless `libraryMode` is `DOWNLOAD_ALL`

Everything else goes into `dependencies.txt` with the jar's relocations applied, and is downloaded
at first start. Each component has exactly one destination, jar or download file -
`MinestomServerSurfPlugin.ShadingRules` decides.

`shaded` is for dependencies that **cannot** be downloaded: anything from a repository that needs
credentials, or that only exists in `mavenLocal()`. `runtimeOnly` extends it.

```kotlin
dependencies {
    shaded(libs.private.plugin)
}
```

The whole resolved closure of a `shaded` declaration is embedded, which pulls in public modules it
depends on; `isTransitive = false` narrows a declaration to the module itself.

`DOWNLOAD_ALL` downloads the surf modules as well, leaving a small jar. `SHADE_ALL` shades
everything: `dependencies.txt` is excluded from the resources and the ASM version is written into
the `org/objectweb/asm/` manifest section, because Mixin reads it there and a shaded ASM has no such
section.

gremlin is configured with `defaultGremlinRuntimeDependency = false` (the bootstrap module brings
the runtime) and `defaultJarRelocatorDependencies = false` (gremlin's default ASM cannot read
current class files), with `me.lucko:jar-relocator:1.7`, `asm` and `asm-commons` added to
`jarRelocatorRuntime` instead.

## Starting a server

surf adds no run task of its own, and `surfMinestomServer { }` has no `runDirectory`. The plugin
applies Gradle's `application` plugin, but its `run` task starts the main class off the class path,
skips the manifest agents and fails with `Mixin is not installed`. Build the jar and start it
yourself:

```
./gradlew shadowJar
java -jar build/libs/<name>-<version>-all.jar
```

It has to be `java -jar` on the shaded jar. The server's agents are declared in the jar manifest
(`Launcher-Agent-Class`, `Surf-Delegate-Agent-Classes`), and a manifest agent only applies when the
JVM is started on that jar — running the main class off a classpath silently skips the mixin
transformer. Wire your own task to `System.in` if you want the console feature to read input.

With the console feature the plugin writes `Enable-Native-Access: ALL-UNNAMED` into the manifest,
which `java -jar` honours, so JLine's `jline-terminal-ffm` provider runs without a warning. A server
that does not start through its jar adds `--enable-native-access=ALL-UNNAMED` to the JVM arguments.

## Logging

Unless the project ships `src/main/resources/log4j2.xml`, the plugin generates one (console plus a
rolling `logs/latest.log`, 30 files). When the console feature is installed, the console appender is
`<PearlConsole>` with `%pearlHighlight{...}`, the file appender strips ANSI with `%pearlStripAnsi`,
and the configuration sets `shutdownHook="disable"`; otherwise the console is a plain `Console`.
Shipping your own file replaces it entirely and must use the same appender, converters and
`shutdownHook` attribute.

Shutdown follows pearl's model. The `ConsoleShutdownAgent` delegate agent calls
`ConsoleShutdown.disableDefaultHooks()` before logging starts, and the server's own shutdown hook
calls `ConsoleShutdown.shutdown()` (the `LogFlush` of the runtime) once the server has stopped, also
for `exitFlushingLogs`. A server that ships its own entry point calls both itself.

pearl is not on Maven Central. The root build already resolves `io.papermc.pearl` from
`repo.papermc.io`; a downstream project that builds the server declares that repository, restricted
to `io.papermc.pearl`. The generated `dependencies.txt` takes its repositories from the project, so
the server downloads pearl from the same place.

## Inside this repository

`local/minestom-example` does **not** apply `dev.slne.surf.api.gradle.minestom-server` - the
published plugin is not available inside this build - so its `build.gradle.kts` reproduces the
manifest attributes, the gremlin wiring and the shadow filter by hand, with a comment saying so. It
is the best place to see what the plugin generates. Build it with `./gradlew
:surf-api-minestom-example:shadowJar` and start the jar with `java -jar`; it listens on
`localhost:25565`. It also shades `surf-api-minestom-example-plugin` in, so the plugins feature
finds it on the class path.
