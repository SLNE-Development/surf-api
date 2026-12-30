---
name: surf-api-standalone
description: Use when surf-api has to run outside a Minecraft server - a plain JVM service, a daemon, a worker, a CLI or a test runtime - booting it with SurfApiStandaloneBootstrap and its bootstrap/enable/shutdown lifecycle, hosting an application's beans in surf-api's root Spring context or handing a Spring Boot context over with adopt, wiring surf-api-standalone into a Gradle project with dev.slne.surf.api.gradle.standalone, starting the runtime for tests with surf-api-standalone-testing or checking conditions with surfContextRunner, or deciding whether a part of the api works at all without a server and what happens when it does not.
---

# surf-api standalone

Sources: `platform/standalone/impl/`, `platform/standalone/testing/`, `aggregate/standalone/`,
`foundation/spring/impl/.../spring/context/SurfRootContext.kt`,
`tooling/gradle-plugin/src/main/kotlin/dev/slne/surf/api/gradle/platform/standalone/`,
`.../platform/SurfApiPlatform.kt` and `.../platform/core/CoreSurfPlugin.kt`.

## What it is for

Most of surf-api lives in `surf-api-core-api` and needs no Minecraft server: configuration,
messages and Adventure components, the event bus, serializers, reflection, the math and random
helpers. Their implementations are beans of surf-api's root Spring context, and surf-api's static
entry points read them from there through the `@InternalSurfApi` `surfBean`. On Paper, Minestom and
Velocity the platform plugin builds that root context. Without a platform there is none, and the
first read fails with `IllegalStateException: surf-api's root context has not been started yet`.

`surf-api-standalone` *is* that missing platform: it builds surf-api's root context, publishes a
minimal `SurfApiCore` bean and runs the `CoreInstance` lifecycle, for a JVM process that is not a
server. Three uses:

1. **A plain JVM service** - a daemon, a worker, an HTTP backend, a CLI - that wants surf-api's
   config, messages, beans and event bus.
2. **A Spring Boot program**, which hands its own context to surf-api with `adopt`. The microservice
   runtime does this for every microservice.
3. **Tests**, through `surf-api-standalone-testing`.

| Directory | Coordinate | What it is |
| --- | --- | --- |
| `platform/standalone/impl` | `surf-api-standalone-impl` | the bootstrap and the implementation |
| `platform/standalone/testing` | `surf-api-standalone-testing` | a JUnit Platform session listener that starts and stops the runtime |
| `aggregate/standalone` | `surf-api-standalone` | the coordinate downstream depends on |

None of them publishes an `-all` (shadowed) variant; depend on the plain coordinate and let the
application's own build assemble its jar.

There is no `platform/standalone/api`: the standalone platform adds no contracts of its own. The
impl module re-exports the whole platform surface through `api` and keeps ABI validation on,
because that surface is what downstream compiles against. `SurfApiStandaloneBootstrap` creates the
root context, so it cannot be a bean of it, and the aggregate's build file explains why it is not
split into an api module.

## `SurfApiStandaloneBootstrap`

`platform/standalone/impl/src/main/kotlin/dev/slne/surf/api/standalone/SurfApiStandaloneBootstrap.kt`
is an `object`. The process calls it itself; there is no plugin and no agent.

```kotlin
suspend fun main() {
    SurfApiStandaloneBootstrap.bootstrap(
        StandaloneApplication(
            name = "worker",
            basePackages = listOf("dev.slne.example.worker"),
            classLoader = WorkerService::class.java.classLoader,
            dataDirectory = Path.of("config"),
        )
    )
    SurfApiStandaloneBootstrap.enable()

    // the api and the application's beans are ready here

    // only when you did not want the shutdown hook:
    // SurfApiStandaloneBootstrap.shutdown()
}
```

| Function | What it does |
| --- | --- |
| `bootstrap(application: StandaloneApplication? = null)` | re-arms the shutdown latch, installs a `NoopPacketEvents` as the PacketEvents api and `load()`s and `init()`s it, builds the root context with `SurfRootContext.create`, installs it for the static entry points (`SurfContexts.install`) before the refresh, runs the root's `onLoad` hooks, then `SurfStandaloneInstance.bootstrap()` |
| `enable(registerShutdownHook: Boolean = true)` | once per `bootstrap`; registers the root context's beans with `@SurfEventHandler` methods on the event bus (`SurfEventHandlerBeans`), runs the root's `onEnable` hooks and the `afterEnable` phase listeners, then `SurfStandaloneInstance.onLoad()` and `onEnable()` (a failure unregisters the beans again), and - unless told otherwise - registers a JVM shutdown hook that calls `shutdown()` in `runBlocking` and then shuts log4j down, if present |
| `adopt(context, application)` | makes a caller-owned `AnnotationConfigApplicationContext` the root; see below |
| `shutdown()` | unregisters the event bus listeners that `enable` registered, so an event fired by a hook reaches no handler bean, runs `SurfStandaloneInstance.onDisable()`, then the `beforeDisable` phase listeners and the `onDisable` hooks, closes the root context and uninstalls it, then terminates PacketEvents. Runs once per `bootstrap`/`adopt`, whichever way it is reached |

`bootstrap` throws `IllegalStateException("surf-api is already bootstrapped")` while a root context
exists; after `shutdown()` the process can bootstrap again. The event bus then is the new root's,
but the static entry points that read through `surfBean` keep the beans of the root they first
read. `enable` throws `IllegalStateException` when nothing was bootstrapped, when it already ran
for the current root, and on a root that `adopt` prepared: that one enables itself when its context
starts. Pass `registerShutdownHook = false` when the process already owns its shutdown sequence - a
test harness or an application framework - and call `shutdown()` from there.

**The application lives in the root context.** A standalone process has a single class loader, so
there are no plugin contexts. The root context always scans `dev.slne.surf.api`. With a
`StandaloneApplication` it also scans the application's `basePackages`, lets every
`ContextContributor` found through `ServiceLoader` contribute (config handles for `@SurfConfig`
classes, NATS), runs the application's `SurfLifecycle` hooks and `ContextPhaseListener` beans with
surf-api's, and runs its `@Scheduled` methods inside surf-api's coroutine scope from `enable` to
`shutdown`, as a plugin context would. The packages must lie outside `dev.slne.surf.api`;
`bootstrap` rejects an overlap with `IllegalArgumentException`. Without an application, beans
outside `dev.slne.surf.api` are not scanned. `StandaloneApplication` lives in
`dev.slne.surf.api.standalone`, takes `name`, `basePackages`, `classLoader` and `dataDirectory` and
rejects empty `basePackages`. The root context scans every class the class loader sees under the
packages; `dataDirectory` is where config handles read and write their files, and `null` for an
application without one. surf-api converts the application into its internal `PluginDescriptor` for
the context contributors.

The root context closes *after* `onDisable`, so a bean holding a connection still answers while
everything that might write to it shuts down.

`SurfStandaloneInstance` is nothing but `internal object SurfStandaloneInstance : CoreInstance()`;
the whole lifecycle is the one in `common/core/impl/.../core/server/CoreInstance.kt`, whose
`bootstrap`/`onLoad`/`onEnable`/`onDisable` are `@MustBeInvokedByOverriders`. `bootstrap()`
initialises `Colors`, `isBootstrapping()` stays true until `onLoad()` clears it, `onEnable`
registers the core listeners (`CoreListenerManager` → `CorePacketListenerManager`) and `onDisable`
unregisters them.

### Handing over a Spring Boot context

`adopt(context, application)`, with a `StandaloneApplication`, prepares a context the caller
creates, refreshes and closes as surf-api's root. Call it from an `ApplicationContextInitializer`,
before the refresh. surf-api scans its own package and runs the contributors; the application's
components come from the caller's own scan, so `application.basePackages` only feeds the overlap
check. The context gets a `SmartLifecycle` bean in phase
`SurfApiStandaloneBootstrap.LIFECYCLE_PHASE` (`0`) that runs the load and enable hooks when the
context starts and `shutdown()` when it stops; beans that need surf-api enabled start in a later
phase. A failing start shuts surf-api down before the failure propagates, and a refresh that fails
earlier undoes the adoption. The lifecycle bean cannot be restarted. surf-api adds no scheduling to
an adopted context; `@Scheduled` there is Spring Boot's own.

A Spring Boot program other than a microservice supplies what the microservice runtime otherwise
does: the property `surf.config-directory` (`SurfProperties.CONFIG_DIRECTORY`), a `shutdown()` on
`ApplicationFailedEvent`, and shutting log4j down after the context closed. The `adopt` KDoc lists
the details.

## What works and what does not

`SurfStandaloneApiImpl` (`.../standalone/impl/SurfStandaloneApiImpl.kt`) is an internal `@Service`
bean extending `SurfApiCoreImpl`, and is deliberately thin:

| Member | Standalone behaviour |
| --- | --- |
| `sendPlayerToServer(uuid, server)` | throws `UnsupportedOperationException("sendPlayerToServer is not supported in standalone mode")` |
| `getPlayer(uuid)` (`@InternalSurfApi`) | always `null`, so `PacketWrapper.sendPacket(uuid)` does nothing |
| `isPlayer(audience)` | always `false` |

It declares no data directory, and neither does `SurfApiCore`. A program picks its own data
directory and passes that `Path` where one is needed, for example as the `dataFolder` of a
`SurfMessageBundle`.

**Available**, because it is all platform-independent and the implementations ship in
`surf-api-core-impl`, which `surf-api-standalone-impl` depends on at `api` scope:

- configuration - Configurate with surf-api's default `@SurfConfigSerializer` beans
  → **`surf-api-config`**
- messages, component building, MiniMessage, `Colors`, pagination → **`surf-api-messages`**
- Spring beans, `SurfLifecycle` and injection → **`surf-api-components`**
- the surf event bus → **`surf-api-events`**
- reflection proxies (`reflectionProxy<T>()`), the algorithms, collections, math and random helpers
- the Adventure stack (api, MiniMessage, the gson/legacy/plain/ansi serializers, the slf4j
  component logger), Guava, dazzleconf, spongepowered-math, commons-lang3/text, flogger and
  commons-math - all re-exported at `api` scope, so they are on your compile classpath

**Not available**, because they are a server's or a proxy's api:

- anything under `dev.slne.surf.api.paper.*` or `dev.slne.surf.api.minestom.*` - sidebars, PDC,
  packet listeners, NPCs, visibility, highlights, inventories, dialogs
- Bukkit, Minestom and Velocity types in general, and therefore everything taking a `Player`,
  `World`, `ItemStack` or `Instance`
- commands: nothing registers a command here, and standalone gets no `commandapi-core`
  (`surf-api-command-upstream` reaches only Paper and Velocity). `CommandRegistrar`,
  `CommandExceptionBuilder` and the types of the Brigadier command DSL still resolve, and the
  runtime ships Brigadier so that a library class that names them loads. A console or a command
  socket is what the DSL needs on top, which only the microservice runtime has; see
  **`surf-api-commands`**
- PacketEvents is only a `NoopPacketEvents` - the surface exists, nothing is sent or received
- Netty beyond `netty-buffer` and `netty-common`, which ship at runtime for `NoopPacketEvents`
  (versioned by `netty-bom`). Code that needs transport, handler or codec declares them itself.
- `sendPlayerToServer`, `getPlayer`, `isPlayer` as listed above
- `@ConditionalOnPlugin`: the condition reads a `PluginPresence` bean that the platforms register
  for plugin contexts, and a root context built by `bootstrap` has none, so a bean carrying it makes
  `bootstrap()` fail with an `IllegalStateException`. Use Spring Boot's conditions, such as
  `@ConditionalOnProperty` or `@ConditionalOnClass`, or Spring's `@Profile` and `@Conditional`
  for a switch a standalone process can flip; see **`surf-api-components`**.

`surf-api-standalone` puts the plain `spring-boot` jar on the class path for those conditions. Its
`SpringBootPropertySource` turns off log4j's own shutdown hook JVM-wide, so the shutdown hook that
`enable()` registers shuts log4j down after `shutdown()`. A process that passes
`registerShutdownHook = false` and uses log4j shuts log4j down itself.

A bean written against the core api works unchanged in standalone; one that touches a platform
type does not. That is the line to check when deciding whether code belongs in
`common/core` or in a platform module - see **`surf-api-build`**.

## Tests

`CoreSurfPlugin` adds `dev.slne.surf.api:surf-api-standalone:<plugin version>` to
`testRuntimeOnly` of every project using `dev.slne.surf.api.gradle.core` as long as testing is
enabled. `CoreSurfPluginTest` asserts exactly that, and the opposite for
`testing { enabled.set(false) }`. That puts the runtime on the classpath; it does not start it.

To start it, put `surf-api-standalone-testing` on the test runtime classpath:

```kotlin
dependencies {
    testRuntimeOnly("dev.slne.surf.api:surf-api-standalone-testing:<version>")
}
```

Its `SurfApiStandaloneTestSession` is a JUnit Platform `LauncherSessionListener`, registered through
`META-INF/services`. It calls `bootstrap()` and `enable(registerShutdownHook = false)` once when the
test JVM's launcher session opens and `shutdown()` when it closes, so every test can use surf-api's
beans and the API that reads them, such as config classes. Inside this repository the infra modules
use it as `projects.surfApiStandaloneTesting`. A test that calls `bootstrap()` itself must not run
with the session listener, because a second `bootstrap()` fails.

### Testing a plugin's conditions

`surfContextRunner()` (`SurfContextRunner.kt`, declare the module with `testImplementation`)
returns a Spring Boot `ApplicationContextRunner` whose contexts resemble a plugin context: their
parent is the running standalone root, and before the refresh each one gets its own primary
`CoroutineScope`, cancelled on close, a `PluginPresence` and the contributions of the root's
`ContextContributor` beans, such as a `ConfigHandle` per `@SurfConfig` class. They process
`@Scheduled` like a plugin context, but start the tasks when the refresh completes, because they
have no enable phase. Components are not scanned; register them with `withUserConfiguration` or
`withBean`. The module brings `spring-boot-test` and AssertJ.

```kotlin
@Test
fun `the cache backs off without caffeine`(@TempDir dataDirectory: Path) {
    val runner = surfContextRunner(
        basePackages = listOf("dev.slne.example.shop"),
        dataDirectory = dataDirectory,
        installedPlugins = setOf("LuckPerms"),
    ).withUserConfiguration(CacheConfiguration::class.java)

    runner.run { context -> assertThat(context).hasSingleBean(PriceCache::class.java) }
    runner.withClassLoader(FilteredClassLoader(Caffeine::class.java)).run { context ->
        assertThat(context).doesNotHaveBean(PriceCache::class.java)
    }
}
```

| Parameter | Default | Meaning |
| --- | --- | --- |
| `name` | `"test"` | the plugin name the contributors see |
| `basePackages` | a package without classes | where the contributors look, for example for `@SurfConfig` classes |
| `dataDirectory` | `null` | where config handles read and write; a `@SurfConfig` class without one fails the context |
| `installedPlugins` | none | the names `@ConditionalOnPlugin` treats as installed |

The fixtures must lie outside `dev.slne.surf.api` when they carry stereotypes, or the root scan of
the test session registers them as well.

## Setting a project up

```kotlin
plugins {
    id("dev.slne.surf.api.gradle.standalone") version "4.0.0"
}

surfStandaloneApi {
    withCoreCommon()
}
```

`StandaloneSurfPlugin` is `AbstractCoreSurfPlugin<StandaloneSurfExtension>("standalone",
SurfApiPlatform.STANDALONE)` and `StandaloneSurfExtension` adds nothing to `CoreSurfExtension`, so
the whole configuration is the shared one: the plugins, Kotlin and Java setup, relocations and the
`testing { }` block described in `surf-api-paper/references/project-setup.md`. The plugin adds no
repository, so the project declares `mavenCentral()` and the surf-api repository. It generates no
plugin class and runs neither `checkSurfPluginClasses` nor `checkNoBundledSpring`: a standalone
process carries Spring itself.

### Redis is an opt-in

A standalone project carries no Redis integration unless it asks for it:

```kotlin
surfStandaloneApi {
    withSurfRedis()
}
```

`withSurfRedis()` adds `dev.slne.surf.api:surf-api-redis-spring:<plugin version>` at scope `api`,
where the other platforms add only `surf-api-redis-api` at `compileOnly`, because their runtime
ships the integration. With the jar on the class path, the root context finds
`RedisContextContributor` and the Redis beans, and a bean of the application injects `RedisApi`.
The application must pass a `dataDirectory` in its `StandaloneApplication`: the contributor installs
it as the Redis data directory, so the configuration is `redis/config.yml` below it, and a root
that hosts an application without one fails to start. A `RedisApi` connects when the context
refreshes, so the Redis server must be reachable by then.

Without the switch no Redis contributor loads. A microservice is not the target: the build of
`surf-api-microservice-runtime` fails with `checkNoRedisIntegration` if its runtime class
path contains `surf-api-redis-spring`.

The one standalone-specific detail besides Redis is the scope. `SurfApiPlatform.STANDALONE` declares
`dev.slne.surf.api:surf-api-standalone:<plugin version>` with scope **`api`**, not `compileOnly` as
the server platforms use - correctly so, since there is no plugin to supply the implementation at
runtime; the process has to carry it. `addSurfApiToClasspath(false)` or
`surfApiScope("implementation")` change that if the project assembles the dependency itself.

Because the extension name follows `surf<PlatformName>Api`, the block is `surfStandaloneApi { }`.

## Related skills

`surf-api-build` for module layout and coordinates; `surf-api-config`, `surf-api-messages`,
`surf-api-components` and `surf-api-events` for the feature areas that work here;
`surf-api-paper` and `surf-api-minestom` for the platforms that do have a server.
