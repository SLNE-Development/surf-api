# Spring migration decisions

This document records how surf-api 4.0 wires its beans with Spring and why each part works the way
it does. It is written for maintainers of surf-api and of the infra libraries under `infra/`. For
the changes that downstream plugin authors must make, see `MIGRATION-4.0.md`.

surf-api 4.0 has no compatibility layer for the dependency-injection API of 3.x.

## Scope

The migration covers:

- every platform: Paper, Velocity, Minestom and the standalone runtime
- the infra libraries: NATS, Redis, the microservice runtime and the database library
- the Gradle plugins that build surf plugins and microservices

It does not cover replacing Configurate, the `SurfEventBus` or CommandAPI.

## Application contexts

Spring Boot runs only in microservices, where one application owns the process and its context is
surf-api's root context. Every other context is a plain `AnnotationConfigApplicationContext`: the
root context on Paper, Velocity, Minestom and the standalone runtime, and every plugin context.
The platforms ship the `spring-boot` and `spring-boot-autoconfigure` libraries without running
Spring Boot, so Boot's conditions and `@ImportAutoConfiguration` work in every context, while
`@EnableAutoConfiguration` and the discovery of auto-configurations are available only in
microservices; see [Spring Boot conditions](#spring-boot-conditions). A standalone program that
wants Spring Boot hands its context to surf-api with `SurfApiStandaloneBootstrap.adopt`, as the
microservice runtime does.

Each JVM has three kinds of context:

Root context
: One per JVM. Holds surf-api's own beans, such as the event bus, the config API and the platform
  bridges.

Import context
: One per plugin. Its parent is the root context. It holds only the beans that the plugin's
  **direct** dependencies export.

Plugin context
: One per plugin. Its parent is the plugin's import context. Holds every bean of the plugin.

On Paper the root is split the same way the plugins are: a root bootstrap context, built in
surf-api's bootstrap phase with surf-api's bootstrap components, and the root context, built in
surf-api's load phase below it with every other surf-api bean. surf-api ships no bootstrap
components, so every surf-api bean is created in the load phase, when the Bukkit server API is
available. A plugin's bootstrap context sits below the root bootstrap context; its import context
sits below the root context and also references the plugin's own bootstrap beans, so the plugin's
full context can inject them. See [Lifecycle](#lifecycle).

surf-api's static entry points read their beans lazily from the installed root context through
`surfBean`. The property caches the bean together with the root it came from and resolves it again
when `SurfContexts` holds another root, so `SurfEventBus.instance` is always the bus that the
current root's beans inject: `call()` and the automatically registered `@SurfEventHandler` beans use
it. While no root is installed, such as during shutdown, the property keeps the bean it read last.
Each entry point is a companion property `@InternalSurfApi val instance by surfBean<T>()`, and a
class that is itself a bean injects the dependency instead. The entry points are not
part of the public API: plugins inject a service or call the extension and top-level functions that
wrap it. An accessor used only in its own module is `internal`; one that other surf-api modules
use is public but carries `@InternalSurfApi`, whose error-level opt-in keeps plugins from compiling
against it. The root build opts every surf-api module into
`@InternalSurfApi`; the Gradle plugin that downstream projects apply does not.

The root contexts scan `dev.slne.surf.api` with surf-api's own class loader. A plugin with a class
loader of its own is invisible to that scan, whatever its package. A plugin that shares surf-api's
class loader, such as one shaded into a Minestom server, must live outside `dev.slne.surf.api`, and
its base package must not contain it either; otherwise the plugin's beans would land in the root
context or surf-api's beans in the plugin context. `SurfContextManager` rejects such a plugin.

That scan names surf-api's components by their fully qualified class name. A standalone
application or microservice shares the root context, and its components keep Spring's short names,
so a class of its own such as `UuidSerializer` does not collide with surf-api's class of the same
simple name.

Platform objects that surf-api's beans need are singletons of the root context: the Paper server
is injectable as `org.bukkit.Server`, the Minestom server as `SurfMinestomServer`. The inventory
framework's `ViewFrame` is a root bean on Paper and Minestom, next to a `ViewFrameAccessor` bean
that wraps it; a plugin injects either.

LuckPerms is a root bean as well, named `luckPerms`. On Paper and Velocity a lazy `@Bean` method
reads it from `LuckPermsProvider`, because LuckPerms registers its api only when it enables, which
can be after the root context is built. On Minestom `withLuckPerms()` registers the running api as
a singleton once the feature has loaded, after the root refresh, and removes it again when the
feature is disabled. The helpers sit in the `SurfLuckPerms` root bean, which resolves `LuckPerms`
through an `ObjectProvider` on every call, so injecting it never forces LuckPerms early. A plugin
bean that wants `LuckPerms` itself injects it as `ObjectProvider<LuckPerms>` or with `@Lazy`.
`SurfLuckPermsImpl` is no component: standalone runtimes and Minestom servers without the feature
have no LuckPerms classes, so each platform that has them publishes it with a `@Bean` method.

### Exports

A plugin exports a bean by implementing an interface annotated with `@PluginApi`. The interface
lives in the plugin's api module; the implementation is an ordinary `@Service`. Everything else,
such as repositories, configuration and internal helpers, stays private to the plugin context.

Exports follow these rules:

- An export is registered in the consumer's import context as a lazy, synthetic definition carrying
  its full generic type, primary, fallback and default-candidate flags and qualifier. On the first
  real lookup the import factory's `createBean` returns the provider's instance instead of creating
  one, and Spring caches it as a singleton. The import context therefore never initializes,
  post-processes or destroys it; its owner manages its lifecycle. Type checks never fetch it.
  `FactoryBean` delivery was rejected: in Spring's fallback match pass it erases a declared generic
  type such as `Repo<Foo>`, which would let the export satisfy a `Repo<Bar>` dependency.
- An export that also implements Spring's `Lifecycle` or `ApplicationListener` is rejected at
  startup, because the consumer context would otherwise start, stop or register it a second time.
- Only singleton beans are exported. A non-singleton bean that implements a `@PluginApi` interface,
  and a bean whose class carries `@PluginApi` instead of an interface, fail the provider's start
  with a message naming the bean; the exporter would otherwise skip them without a report.
- `@Qualifier` and `@Primary` travel on the export's definition.
- Two different exports under one import name fail the consumer's start; a dependency listed under
  its name and an alias is imported once.
- Only direct dependencies are visible. A plugin re-exports a transitive dependency only explicitly.
- If two dependencies export the same type, a single-valued injection fails the consumer's start,
  also when it is optional (`T?`, `Optional<T>`, `ObjectProvider.getIfAvailable`), and a
  programmatic lookup by type finds no unique bean; only `ObjectProvider.getIfUnique` returns
  `null`. The consumer selects one with `@Qualifier`. Neither load order nor a provider's `@Primary`
  or `@Priority` decides.
- A provider that is disabled while plugins importing from it are still open keeps its contexts
  open until the last of them closes, so no consumer ever holds a destroyed bean.
- Only a plain `@Qualifier` value travels with an export; custom qualifier annotations do not.
  `@Fallback` and default-candidate flags do.

### Soft dependencies

A soft dependency is used only through an adapter bean annotated with `@ConditionalOnPlugin`.
Spring evaluates the condition from bytecode metadata without loading the class, so the adapter's
reference to the dependency's API never triggers a `NoClassDefFoundError` when the dependency is
absent. The rest of the plugin injects the adapter's interface as a nullable type.

One `@ConditionalOnPlugin` stands for one plugin and holds when any of its names is installed, so
code shared by several platforms can list a plugin's per-platform names. The annotation is
repeatable; every repetition must hold.

The plugin named in `@ConditionalOnPlugin` must be a declared dependency, optional for a soft one.
On Velocity the condition is evaluated in the plugin's load phase, and Velocity only knows the
plugins it created before.

surf-api's own Paper root context evaluates the condition as well: Paper's root bootstrap context
holds the `PluginPresence`, and the root context finds it there. Each placeholder provider hook,
one per placeholder plugin, is conditional that way, and the hook that registers expansions injects
them as a list. The bootstrap context receives the presence only after its own component scan, so
surf-api's own `@BootstrapComponent`s cannot carry the condition.

### Spring Boot conditions

Every runtime ships `spring-boot` and `spring-boot-autoconfigure`: `surf-api-spring-impl` depends
on them, the Paper, Velocity and Minestom jars shade them, and `surf-api-spring-api` declares them
`compileOnlyApi`. surf-api uses them for their conditions and failure analyzers only. No
`SpringApplication` runs; every context stays a plain `AnnotationConfigApplicationContext`, so
Boot's logging system, environment post-processors, config data and auto-configuration discovery
never run.

- **Supported:** `@ConditionalOnClass`, `@ConditionalOnMissingClass`, `@ConditionalOnBean`,
  `@ConditionalOnMissingBean`, `@ConditionalOnSingleCandidate`, `@ConditionalOnProperty`,
  `@ConditionalOnResource`, `@ConditionalOnExpression`, `@ConditionalOnJava`,
  `@ConditionalOnThreading`, `@ConditionalOnCloudPlatform`, and conditions built on
  `SpringBootCondition`, `AnyNestedCondition`, `AllNestedConditions` and `NoneNestedConditions`.
  `@ConditionalOnWarDeployment` is unsupported: it needs `spring-web`, which no runtime ships.
- **Class loader.** Conditions run with the plugin's class loader, which each plugin context uses
  as its class loader and resource loader. `@ConditionalOnClass` therefore sees what the plugin
  sees. On Paper, `getResource` searches only the plugin's own jar, so `@ConditionalOnResource`
  finds only the plugin's own resources there.
- **Properties.** The environment of every context is Spring's `StandardEnvironment`: system
  properties and environment variables. There is no per-plugin property source and no
  `application.yml`; plugin settings belong in a `@SurfConfig` class.
- **Bean conditions** keep Boot's default `SearchStrategy.ALL`: they see the plugin's own beans,
  the exports of its direct dependencies in its import context, and the root context.
  `SearchStrategy.CURRENT` sees only the plugin's own context. `SearchStrategy.ANCESTORS` fails in a
  root context, which has no parent. A bean condition sees only the definitions registered before
  it is evaluated, so it belongs on `@Bean` methods and auto-configurations.
- **`@ConditionalOnMissingBean` on a scanned class is rejected.** Spring evaluates the condition
  after the scan registered the class, so the class matches itself and always removes itself.
  surf-api's component scan of every context, the root context included, fails with an
  `IllegalStateException` naming the class when a scanned class carries the annotation directly or
  as a meta-annotation. A default implementation carries `@Fallback`; a `@Bean` method may carry
  `@ConditionalOnMissingBean`. A `@ComponentScan` that a plugin declares itself runs Spring's plain
  scanner, which neither rejects such classes nor leaves `@AutoConfiguration` classes out.
- **Auto-configurations** enter a context only through
  `@ImportAutoConfiguration(classes = [...])`. Discovery from
  `META-INF/spring/*.AutoConfiguration.imports` is unsupported: Paper's plugin class loader hands
  out only the plugin's own jar from `getResources`, so the files of surf-api and of other plugins
  stay invisible. Classes annotated with `@AutoConfiguration` are left out of the component scan,
  as Spring Boot leaves them out; `@AutoConfigureBefore`, `@AutoConfigureAfter`,
  `@AutoConfigureOrder` and the `before`/`after` attributes of `@AutoConfiguration` order the
  imported classes.
- **Failure analysis.** When a plugin context or a root context fails to start,
  `ContextFailureAnalysis` runs the `FailureAnalyzer`s registered in the `spring.factories` that
  surf-api's class loader sees, before the context closes. If one recognizes the failure, it is
  rethrown as `ContextFailureAnalyzedException`, whose message carries Boot's description and
  action. A plugin context wraps that exception in its `PluginContextException`;
  `SurfRootContext.create` throws it directly. Both exceptions live in `surf-api-spring-api`,
  because standalone programs and microservices catch them, while `surf-api-spring-impl` is
  internal. A failed refresh destroys every singleton, so `buildManagedContext` obtains the
  context's `ConditionEvaluationReport` before the refresh, registers it again for the analyzers and
  logs it at debug level under `ContextFailureAnalysis`'s logger. A failure of the analysis itself
  is added to the original exception as suppressed.
- **Logging.** spring-boot registers `SpringBootPropertySource`, which turns off log4j's shutdown
  hook, a logback `Configurator`, which sets logback's root level, and a log4j plugin cache.
  `excludeSpringBootLogging()` in `buildSrc` leaves all three out of the Paper, Velocity and
  Minestom jars. The Minestom server and standalone programs put the plain `spring-boot` jar on the
  class path, where log4j picks the property source up: the Minestom server's log4j configuration
  turns its shutdown hook off anyway and flushes the logs itself, and the shutdown hook of
  `SurfApiStandaloneBootstrap.enable` shuts log4j down after surf-api.
- **Tests.** `surfContextRunner()` in `surf-api-standalone-testing` returns an
  `ApplicationContextRunner` whose contexts sit below the standalone root and receive the
  contributions of a plugin context, so a test checks conditions with and without classes
  (`FilteredClassLoader`) and beans.

## Plugin integration

The Gradle plugin generates the platform main class for Paper, Velocity and Minestom, and on Paper
also the bootstrapper: `GeneratedSurfPlugin` and `GeneratedSurfBootstrapper` in the plugin's base
package. A plugin that needs its own class names it in the Gradle plugin (`mainClass`,
`bootstrapper`, `velocityPluginFile.main`, `minestomPluginFile.main`). The task
`checkSurfPluginClasses`, run by `check` and before every jar, verifies from the class files that a
named class extends `SurfPaperPlugin`, `SurfPaperBootstrapper`, `SurfVelocityPlugin` or
`SurfMinestomPlugin`; the lifecycle methods of those classes are final, so they cannot be
overridden. `verifyPluginClasses = false` turns the check off for a plugin that is not a surf
plugin yet.

`SurfVelocityPlugin` has a no-argument constructor and loads the plugin from a private Guice
`@Inject` method that takes the `PluginContainer`. Velocity creates each plugin with
`Injector.getInstance`, which runs the constructors and then injects members, superclass members
first, before Velocity creates the next plugin. The context is therefore built after the subclass
constructor and its property initializers, while the dependency order of the load phases stays
intact. `@Inject` fields and methods of the subclass are injected only after the load phase.

On Paper, `surfPluginDependency("name")` declares another surf plugin as both bootstrap and server
dependency, required, with joined class path and loaded before. Other plugins stay plain server
dependencies: a required bootstrap dependency on a plugin without a bootstrapper makes Paper skip
the dependent plugin. CommandAPI is always added as a server dependency with joined class path,
because Paper does not pass its classes on through surf-api.

The plugin instance is the primary bean of the plugin context and can be injected by its concrete
type and by every supertype. The platform creates the instance, but the context manages it like any
other singleton: it injects `@Autowired` members, runs the `Aware` callbacks, `@PostConstruct` and
every `BeanPostProcessor` on it, and calls `@PreDestroy` and `DisposableBean.destroy` when it
closes. Only Spring's inferred `close()` or `shutdown()` call is suppressed, because the platform
owns the instance. Cleanup belongs in either `onDisable` or `@PreDestroy`, not both, or it runs
twice. The surf-api plugin itself is a fallback bean of the root context, for surf-api's own
beans; the plugin's primary instance wins over it, so `Plugin` inside a plugin context resolves to
that plugin's own instance.

Component scanning starts at the longest common package of the plugin's own sources and reads only
the plugin's own jar. The Gradle plugin computes that package from the `package` declarations of
the main sources; `basePackage` overrides it. It rejects an empty package and every package that
contains surf-api's own, such as `dev.slne.surf`, and on Minestom also packages inside it, because a
Minestom plugin can share surf-api's class loader. The generated classes sit in that package, which
is how the runtime learns it. With a named class instead, the runtime scans that class's package and
`basePackage` has no effect; the build warns if the class's package misses part of the sources.
`generatePluginClass = false` turns generation off for a module that is not a plugin itself.

The task `checkNoBundledSpring`, run by `check` and before every shadow jar task, fails a Paper,
Velocity or Minestom plugin whose shadow jar would contain Spring, which ships inside surf-api. It
reads the configurations the shadow jar bundles and fails on a module of an `org.springframework`
group and on any bundled jar or zip with unrelocated `org/springframework/` entries, at the root or
under `META-INF/versions/<n>/`, so a fat jar that carries Spring under another coordinate is
caught too. It runs only while surf-api is `compileOnly`, because a plugin that bundles surf-api
also bundles its Spring. The plain `jar` task bundles nothing and does not wait for it.
`allowBundledSpring = true` turns it off; standalone applications, Minestom servers and
microservices never run it.

## Lifecycle

`SurfLifecycle` gives beans the suspending hooks `onLoad`, `onEnable` and `onDisable`;
`SurfBootstrapLifecycle` adds `onBootstrap` on Paper. The bootstrap hook is an interface of its own
because implementing it decides when Paper creates the bean (see below), and Kotlin compiles a
forwarding method for every interface default into each implementing class, so an optional hook
inside `SurfLifecycle` could not be told apart from an overridden one. Within a context, the
hooks run in the order in which the beans finished initializing, which is a valid dependency order,
and `onDisable` runs in reverse; `@Order` moves a bean ahead of the unordered ones. Constructors and
`@PostConstruct` only wire objects; they must not block or need loaded worlds.

surf-api drives each plugin context through the platform's phases:

| Platform | Refresh | `onLoad` | `onEnable` | `onDisable` and close |
|---|---|---|---|---|
| Paper | plugin bootstrapper, followed by `onBootstrap` | plugin `onLoad` | plugin `onEnable` | plugin `onDisable` |
| Velocity | Guice member injection | Guice member injection | `ProxyInitializeEvent` | `ProxyShutdownEvent` |
| Minestom | plugin manager load | plugin manager load | plugin manager enable | teardown |
| Standalone | `bootstrap` (root only) | `bootstrap` | `enable` | `shutdown` |

On Paper a plugin's first context is built in the bootstrap phase, because plugins such as
surf-core already do work there. The Gradle plugin generates a bootstrapper unless the plugin names
its own, and declares every surf plugin listed with `surfPluginDependency` as a bootstrap and
server dependency, so the contexts of those dependencies exist when the plugin bootstraps; surf-api
builds its root bootstrap
context in its own bootstrapper and its root context in its own load phase. Paper's
`BootstrapContext` is injectable during the bootstrap phase.

In the bootstrap phase a plugin sees only the classes of its bootstrap dependencies, so the APIs of
Bukkit plugins such as LuckPerms or PlaceholderAPI are out of reach, and Paper has not created the
plugin instance yet. Refreshing the plugin's whole context then would fail: Spring loads and
inspects every bean class during a refresh, even one it creates later, so a bean extending
PlaceholderAPI's `PlaceholderExpansion` or a `@Bean` method returning `LuckPerms` would break the
bootstrap. A Paper plugin therefore has two contexts:

Bootstrap context
: Built in the bootstrap phase below the root bootstrap context. It holds only the plugin's
  components that implement `SurfBootstrapLifecycle` or carry `@BootstrapComponent`, found by
  reading bytecode metadata without loading a class. Their dependencies must be such components
  themselves or the beans the bootstrap context registers: Paper's `BootstrapContext` and the
  `Plugin` proxy.

Plugin context
: Built in the load phase, below the plugin's import context, which sits below the root context
  and references the bootstrap beans. It holds every other component, can inject the bootstrap
  beans, and evaluates
  `@ConditionalOnPlugin` against Bukkit's plugin manager.

A bootstrap bean must not depend on a non-bootstrap plugin's API, must not use the Bukkit server
API and must not dispatch to the main or region thread, which does not tick yet. The hooks of the
bootstrap context's beans run before those of the plugin context, and `onDisable` in reverse.

The plugin instance is injectable as `org.bukkit.plugin.Plugin` in the bootstrap context as a proxy
that forwards to the instance once Paper created it; it compares equal to the instance, the way
Bukkit compares plugins, so listeners and tasks registered through it are cleaned up with the
plugin. The plugin context injects the instance itself under every type it has. The proxy
(`PluginInstanceHolder` in `platform/paper/impl`) forwards every call reflectively and throws
until Paper has created the instance in the load phase. Keep it for registration and setup; code
that runs per tick injects the instance in the plugin context instead.

The plugin's hooks block the thread Paper calls the phase on, which on Paper is the main thread for
load, enable and disable. A hook may wait for its own plugin's `PaperDispatchers.main` work, which
the blocked phase runs itself, and for the `main` work of other plugins and surf-api while its
thread stands in for the main thread (see [Paper dispatchers](#paper-dispatchers)). It must not
wait for Folia region or entity work or for a task handed to the Bukkit scheduler directly. A
plugin whose load phase failed is never enabled; Paper disables it instead.

SurfCanvas runs a plugin's disable phase on a thread of its own, `Plugin Disable - <name>`, and
continues without it once a configured timeout passes. While the server stops, that thread acts for
the region shutdown thread and passes every ownership check as it does, although the region threads
are already halted: a disable hook can read and change players and their inventories, but cannot
teleport or load chunks. A plugin disabled while the server keeps running gets a plain thread that
owns no region and no player. The plugin's `PluginDisableEvent` fires before the phase, on the
thread that disables the plugin; while the server stops, that is the region shutdown thread.
surf-api ends a plugin's temporary inventory sessions in that event, so a disable hook meets them
ended, and `endAsync()` returns `false` there without waiting for the halted region threads.
A hook of a plugin disabled while the server keeps running can wait for its own `main` work, which
runs on the disable thread, but not for another plugin's or surf-api's: that work runs on the
global region, whose thread may be the one that waits for the disable to finish. Nor can any hook
wait for the `main` work of a plugin whose own phase thread waits for this disable: that work runs
only in its own phase, so neither finishes before the timeout.

There is no hot reload or unloading. At shutdown, contexts close in reverse dependency order:
consumers and their import contexts first, then providers, then the root context.

### Startup steps

Every context surf-api builds, root, plugin and import contexts alike, records Spring startup
steps. With `-Dsurf.startup.jfr=true` all of them share one `FlightRecorderApplicationStartup`, so
Java Flight Recorder captures surf-api's steps and Spring's own (`spring.context.refresh`, bean
instantiation and so on) with consistent parent ids. Without the property the steps go to
`ApplicationStartup.DEFAULT` and cost nothing. Start the recording with the JVM, for example
`-XX:StartFlightRecording=filename=startup.jfr`, and open it in JDK Mission Control under
*Spring Application*.

| Step | Tag | Covers |
|---|---|---|
| `surf.context.build` | `displayName` | component scan, contributors and refresh of one context |
| `surf.plugin.bootstrap` | `plugin` | the `onBootstrap` hooks |
| `surf.plugin.load` | `plugin` | the `onLoad` hooks |
| `surf.plugin.enable` | `plugin` | the `onEnable` hooks and the `afterEnable` phase listeners |
| `surf.plugin.disable` | `plugin` | the `beforeDisable` phase listeners and the `onDisable` hooks |

The root contexts tag their phase steps with `surf-api`, or with the hosted application's name.
A context that `SurfApiStandaloneBootstrap.adopt` takes over keeps an application startup its
creator installed, and its refresh is not a `surf.context.build` step, because the caller runs it.

Independently of the property, each plugin logs one info line after its enable phase, through the
logger `dev.slne.surf.api.spring.context.PluginContext` (`SurfRootContext` for the root contexts):

```text
Plugin 'shop' started: build 41 ms, bootstrap 0 ms, load 3 ms, enable 12 ms
```

The build duration sums the bootstrap context and the plugin context on Paper. The import context
of a plugin records only Spring's own refresh step, outside the plugin's `surf.context.build` step
and its build duration.

The root contexts log the same line, starting with `Root context of 'surf-api'` (or the hosted
application's name). On Paper the root bootstrap context logs a line of its own, starting with
`Root bootstrap context of 'surf-api'`.

## Coroutines

surf-api does not use mccoroutine. Plugin scopes, the Paper dispatchers and the entity context are
surf-api code; see [Rejected alternatives](#rejected-alternatives).

### Scopes

Every plugin context and surf-api's root context hold a `CoroutineScope` bean, built on every
platform by `surfCoroutineScope(owner, ...)`. The owner is the plugin's name on Paper, its id on
Velocity and Minestom, and `surf-api` for the root. The scope has:

- a `SupervisorJob`
- the coroutine name `surf-<owner>`
- a handler that logs uncaught failures through the commons-logging logger `surf-coroutines` as
  `Unhandled exception in a coroutine of '<owner>'`
- the plugin's class loader as thread context class loader; a Minestom plugin without a jar of its
  own gets the server class loader
- `Dispatchers.Default` as default dispatcher

The plugin's scope is primary, so a plugin bean that injects `CoroutineScope` gets its own, not the
root's. Lifecycle hooks run with the scope's elements, without its job, dispatcher and exception
handler.

The thread context class loader travels as `ContextClassLoaderElement`, and blocking code switches
it with `withContextClassLoader`. Both live in `surf-api-spring-impl`
(`dev.slne.surf.api.spring.context`) and are public but `@InternalSurfApi`, so the platform
runtimes and the Redis and NATS integrations share one implementation.

The plugin context owns the scope: it cancels it once the disable hooks have run, and again when its
contexts close, even if the close is deferred because other plugins still import from it. A context
that cannot be built cancels the scope it was given. Paper's bootstrap contexts have no scope.

The default dispatcher is `Dispatchers.Default`, not the server thread. Paper refuses to run a
plugin's tasks before it is enabled and after it is disabled, so a scope that defaults to the
server thread would stall or cancel every coroutine that resumes during load or disable. Code that
has to run on the server thread asks for it explicitly. On Paper, suspending command executors and
arguments default to the declaring plugin's scope with its main dispatcher. An executor whose
sender is an entity, a player included, runs on `PaperDispatchers.entity(sender)` instead, because
on Folia and SurfCanvas the global region that runs `main` owns no player. It resumes there after
every suspension point and is cancelled at the next resumption once the entity is removed. The
executors of other senders, such as the console, and the arguments run on `main`. A scope passed to
an executor is used as it is. On Velocity and Minestom, suspending executors and arguments default
to a shared surf-api scope that belongs to no plugin; a `scope` argument, such as the plugin's own
scope, replaces it.

### Paper dispatchers

Every plugin context and the root context hold a `PaperDispatchers` bean with `main` (the server
thread, on Folia the global region), `region(...)`, `entity(entity)`, and `async`, which is
`Dispatchers.Default`. The dispatchers admit work by the plugin's lifecycle rather than by Paper's
scheduler, which throws or silently drops the tasks of a plugin that is not enabled:

- Before the plugin is enabled, work is parked and handed to Paper when it is.
- While a lifecycle phase blocks its thread, the phase's event loop runs the main work of its own
  plugin, so a hook can always wait for it.
- The main work of other plugins and of surf-api joins the newest phase whose thread stands in for
  the main thread: the global tick thread, or on Folia a phase thread that started while the global
  region did not tick, until a selection finds the region ticking, that is, during startup and
  while the server stops. That phase never stands in again, and work it already accepted stays in
  it. Otherwise the global region runs the work, and a hook must not wait for it.
- On Paper, where the server thread also runs every region and entity, a phase on that thread
  takes region and entity work as well. On Folia that work stays with the region threads, and a
  hook must not wait for it.
- Each phase owns its loop. Overlapping phases keep their own plugin's work apart, and a loop that
  ended never takes work again. Work a loop accepted and did not run is admitted again when the
  loop ends, without the loop's thread. A phase whose thread is stuck keeps its loop until the
  phase ends or its plugin is closed: the loop holds the work it accepted and keeps taking the work
  these rules route to it.
- When the plugin starts to disable, everything Paper still holds is released before the hooks run,
  and later work is rejected.

A rejected block is never dropped. The dispatcher cancels the coroutine and runs the block on
`Dispatchers.IO`, where the cancellation surfaces at the suspension point; the same happens when an
entity is removed before its work ran. Each block runs or is rejected exactly once. The
cancellation surfaces even inside `withContext(NonCancellable)`, because it cancels that block's
own job; `finally` blocks run on the IO thread and must not touch the entity or the world, and
cleanup that has to finish after the plugin is disabled stays on `Dispatchers.IO`.

`entity.withEntity { }` takes a block that does not suspend, like Minestom's. If the entity is
removed or the plugin disabled before the block runs, the block never runs and the call fails with a
`CancellationException`; it is the safe way to touch an entity. `Int.ticks` is the nominal duration
of that many ticks, 50 ms each, on Paper and Minestom alike.

`delayTicks(n)` waits for `n` real ticks of the scheduler that owns the current dispatcher: the
global scheduler for `main` and for a dispatcher that owns none, the region's for `region(...)` and
the entity's for `entity(...)`. It bypasses the lifecycle loops: Paper's delayed task resumes the
coroutine, and the dispatcher routes the continuation. A wait is parked until the plugin is enabled
and cancelled when it starts to disable, because Paper drops the delayed tasks of a disabled plugin
without calling them. A hook must not wait for it, because no tick passes while the hook blocks the
thread that ticks the server.

Code that is not a bean, such as the API's extension functions, finds a plugin's scope and
dispatchers through `SurfPaperPluginRuntime.coroutineScope(plugin)` and `dispatchers(plugin)`.

### Listeners and commands

Paper gets no bridge for suspending listeners. A Bukkit event is synchronous, so a suspending
listener could not reliably cancel it or know which thread it resumes on; Paper listeners launch
their own coroutines instead. Velocity supports suspending `@Subscribe` handlers, because
Velocity's event system is asynchronous by design and lets a handler finish later. A suspending
handler runs as a child of the `CoroutineScope` of the plugin whose class loader defined the
listener, and of surf-api's scope for any other listener. It resumes on that scope's dispatcher.
Disabling a plugin cancels its in-flight handlers, and a handler of a disabled plugin starts
cancelled, so Velocity still completes its event. Cancellation is cooperative and the plugin's
context does not wait for the handlers, so a handler that blocks or ignores cancellation can
outlive the disable. Commands use surf's own suspending executors.

The executor DSL's default scope is looked up by a function that downstream code inlines, so a
plugin compiled against surf-api 3.x has to be recompiled.

### Scheduling

Every full plugin context processes Spring's `@Scheduled` without `@EnableScheduling`, and every
task runs inside the plugin's `CoroutineScope`, so no task outlives its plugin. The code lives in
`foundation/spring/impl/.../spring/scheduling/`; `preparePluginContext` installs it, so the
platforms and `surfContextRunner` get it alike.

Processor
: `SurfScheduledAnnotationProcessor` extends Spring's `ScheduledAnnotationBeanPostProcessor` and
  sits under Spring's processor name,
  `TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME`. A
  `BeanDefinitionRegistryPostProcessor` registers it after `ConfigurationClassPostProcessor` has
  read the configuration classes, replacing whatever an `@EnableScheduling` declared there. A
  definition registered beforehand would lose to the `@Bean` method or fail the refresh when
  bean definition overriding is off; registering afterwards wins in both modes.

Schedulers
: Each context holds coroutine-backed Spring `TaskScheduler` beans: `surfTaskScheduler` on the
  dispatcher of the plugin's scope, `SurfSchedulers.DEFAULT` on `Dispatchers.Default`,
  `SurfSchedulers.IO` on `Dispatchers.IO`, and on Paper `PaperSchedulers.GLOBAL_REGION` on
  `PaperDispatchers.main`. The named ones are `@Fallback` beans, so an unqualified `TaskScheduler`
  injection gets `surfTaskScheduler`. The processor routes a method without `scheduler` to
  `surfTaskScheduler` rather than through Spring's search for a unique or `taskScheduler` bean,
  which fails over to a private executor outside the plugin's scope. There are no location or
  entity schedulers: a scheduled method switches with `PaperDispatchers.region` or
  `entity.withEntity`. `SurfSchedulers` lives in `surf-api-spring-api`, the API module every plugin
  already compiles against for its Spring annotations, and holds nothing but constants.

Suspending methods
: Spring runs a suspending `@Scheduled` method through Reactor on `Dispatchers.Unconfined`,
  outside any plugin scope, blocks a scheduler thread for `fixedDelay`, and lets `fixedRate` runs
  overlap. surf-api handles these methods itself: it reads the trigger with Spring's public parts
  (`CronTrigger` over `CronExpression`, `DurationFormatterUtils`, the embedded value resolver) and
  runs a loop on the selected scheduler's dispatcher. `fixedDelay` runs, then waits; `fixedRate`
  keeps fixed start times, skips the starts a long run missed and never overlaps; `cron` waits for
  the expression's next time. A suspending method takes no parameters. Methods that do not suspend
  go through Spring and run as coroutines on the same schedulers, with the same rules: one task's
  runs never overlap, a missed rate start is skipped rather than caught up, and a failing run is
  logged and the task continues.

Lifecycle
: The processor holds back Spring's start on `ContextRefreshedEvent`. Tasks start in the
  processor's `afterEnable`, after every `onEnable` hook: a scheduled method may rely on what
  `onEnable` prepared, and Paper's main dispatcher would park the work until then anyway. A bean
  created later starts its tasks at once. `beforeDisable` cancels every task and waits up to five
  seconds for running ones, then logs a warning and lets the hooks run; the scope's cancellation
  after the hooks and the context's close end whatever is left. An invalid trigger or an unknown
  `scheduler` fails the refresh for both kinds of method, before any `onEnable` hook runs. Paper's
  bootstrap contexts have no scope and no scheduling. A standalone root built for an application
  schedules like a plugin context between `enable` and `shutdown`; a context handed to `adopt`
  keeps Spring Boot's scheduling. `surfContextRunner` contexts start their tasks when the refresh
  completes, because they have no enable phase.

### Minestom

Minestom uses its own dispatchers. The plugin manager creates each plugin's scope while the plugin
is constructed, so property initializers can use it, and hands it to the plugin context, which owns
it from then on.
`entity.withEntity { }` cancels instead of waiting forever when the entity is removed before the
block ran.

## Default configuration of plugin contexts

Spring does not inherit bean post-processors from a parent context, so surf-api sets up every
plugin context on its own. Each context gets the lifecycle hook runner, a bean post-processor that runs
the hooks of the `SurfLifecycle` and `SurfBootstrapLifecycle` beans. A plugin's full context then
receives, in this order:

1. The `PluginPresence` that `@ConditionalOnPlugin` evaluates.
2. The plugin's components, found by the component scan.
3. The plugin's `CoroutineScope`, as primary bean, and the scheduling beans that run `@Scheduled`
   methods inside it (see [Scheduling](#scheduling)).
4. The contributions of every `ContextContributor` bean in the root context.
5. The platform's beans: the plugin instance, as primary bean, and the plugin's `ComponentLogger`
   (`surfPluginLogger`, named after the plugin, as fallback bean) on every platform; the plugin's
   `PaperDispatchers`, as primary bean, on Paper; `ProxyServer` and the plugin's
   `PluginContainer` on Velocity.

The root context holds the platform's server: `org.bukkit.Server` on Paper, `SurfMinestomServer`
on Minestom; on Velocity every plugin context holds `ProxyServer`. surf-api registers no `Path`
bean: the data folder is no unique type, and a plugin reads it from its platform.

surf-api ships four contributors in its Paper and Velocity plugin jars and its Minestom runtime:
`SurfConfigContributor` registers a `ConfigHandle` for every `@SurfConfig` class,
`ReflectionProxyContributor` a lazy bean for every `@ReflectionProxy` interface,
`NatsContextContributor` the plugin's NATS client and the NATS post-processors, and
`RedisContextContributor` the plugin's `RedisApi`. Bootstrap contexts get no contributions,
because the root context does not exist yet in Paper's bootstrap phase.

Every `PluginDescriptor` carries the plugin's data folder: Paper's `BootstrapContext.dataDirectory`,
`plugins/<id>` next to surf-api's own folder on Velocity, and the plugin manager's folder on
Minestom.

## Configuration

Configuration uses Configurate. Spring's `@ConfigurationProperties` only binds values; it cannot
write defaults with comments, save edits made in game, run versioned migrations or apply the
constraint annotations.

A config class carries `@ConfigSerializable` and `@SurfConfig`:

```kotlin
@ConfigSerializable
@SurfConfig("data/shop.yml", migrations = [ShopV1::class, ShopV2::class])
data class ShopConfig(val discount: Double = 0.0)
```

- `@SurfConfig` also works as a meta-annotation: a custom annotation that carries
  `@SurfConfig(path)` marks a config class the same way.
- The path is relative to the plugin's data folder, may contain subfolders and must not leave it.
  Its extension picks the format: `.yml` or `.yaml` for YAML, `.json` for JSON.
- A migration's version is its position in `migrations`, starting at 1, so a migration is only
  ever appended. Each one is a Kotlin `object` or has a constructor without parameters. A
  `ConfigMigrations<ShopConfig>` bean replaces the array with explicit, sparse versions and lambda
  migrations; declaring both fails the start. `versionKey` names the root-level key of the stored
  version.
- Beans inject `ConfigHandle<ShopConfig>`, which offers `value`, `reload(validate)`, `edit { }` for
  classes with mutable properties, `update { it.copy(...) }` for immutable ones, and `save()`.
  Injecting the data class directly would hand out a stale value after a reload. The handle
  serializes its operations, because Configurate's loader and node are not thread-safe.
- `reload` migrates a candidate in memory and installs it only after `validate` returns, so a
  rejected file leaves value and file untouched. It writes the file only when a migration ran:
  rewriting on every reload would drop the formatting an operator chose.
- The config contributor finds `@SurfConfig` classes in the plugin's own jar, the same way the
  component scan does, and registers one handle per class with the class as its exact type
  argument. The class itself is no bean.
- The file is read, migrated and written back with its defaults when the plugin's context starts,
  so a broken file fails the plugin's start instead of its first use. `@SurfConfig(lazy = true)`
  moves the read to the first access of the handle, or to `ConfigHandle.load()`; the declaration,
  migrations and serializers are still validated at the start. A failed lazy load is not cached:
  it propagates, and the next access reads the file again under the handle's lock.
- Code that is not a bean reads a handle through `configHandle<ShopConfig>()` or
  `by surfConfig<ShopConfig>()`. The contributor registers the plugin's context in
  `SurfConfigContexts` before the refresh, keyed weakly by the plugin's class loader, and removes
  it when the context closes. A lookup picks the active context whose loader sees the class and
  that declares the contributor's handle bean (`SurfConfigContexts.handleBeanName`), because a
  shaded application shares surf-api's loader with other plugins. Other `ConfigHandle` beans of
  the class are ignored. No registry keyed by class exists: one would keep a plugin's classes alive after the
  plugin is gone, which is why `SurfConfigApi` and its companion classes were removed.
- Files outside a plugin's data folder, files whose path is known only at runtime and files read
  before a context exists go through `ConfigHandles.open(path, format, migrations)`. The caller
  owns and closes that handle.
- Serializers are beans annotated with `@SurfConfigSerializer`, never a shared registry that
  plugins write into. Each `@SurfConfig` file gets its own `TypeSerializerCollection`, the first
  match winning: the serializers its `@SurfConfig(serializers)` names, the plugin's `applyToAll`
  serializers, Configurate's object mapper for `@ConfigSerializable` types, and the `applyToAll`
  serializers of the root context, which hold surf-api's defaults for core and platform types. The
  object mapper sits before the root level so that a `@ConfigSerializable` class keeps the 3.x
  object-mapper format when a root default matches a supertype, as Paper's
  `ConfigurationSerializable` catch-all does; Bukkit serialization applies only to types without
  `@ConfigSerializable`. An annotated enum skips the object mapper, which cannot build one, and
  goes to the root enum serializer. A plugin's level reads only beans its own bean factory
  declares, never those of its import context, so no plugin's serializer reaches another plugin.
  Within one level, a serializer for a subtype is registered before one for its supertype; two
  serializers for the same type fail the start. Configurate's own defaults come last.
- The type of a serializer is the type argument of its `TypeSerializer` supertype, resolved with
  geantyref so generic arguments survive, or `ScalarSerializer.type()`. Paper's registry
  serializers are built per registry and supplied through the internal
  `DefaultConfigSerializerSource`, because a registry missing on an older server must be skipped.
  The annotated root defaults are validated once the root context has started; a source's output
  is validated each time a collection is built, because Paper's registry source supplies nothing
  during the bootstrap phase.
- `ConfigHandles.open` takes serializers of its own, then the root level; plugin serializers never
  apply. In an application hosted by the root context, its `applyToAll` serializers join the root
  level, so overriding a default there, or serializing a `@ConfigSerializable` class of the
  application differently, goes through `@SurfConfig(serializers)`.

Microservices use the same mechanism for their own configuration. surf-database-r2dbc, surf-nats
and surf-redis read their files once through `ConfigHandles.open` and close the handle again.

## Events, listeners and commands

The `SurfEventBus` carries events between plugins; Spring events only travel from a
context to its ancestors.

In the enable phase, surf-api registers every listener bean of a plugin context and unregisters it
on disable:

- Paper: beans implementing `Listener`
- Velocity: beans with `@Subscribe` methods
- Minestom: beans of type `EventNode`, attached to the plugin's event node
- every platform: beans with `@SurfEventHandler` methods

On Velocity the listener beans are registered while Velocity fires `ProxyInitializeEvent`, so their
handlers for that event never run; a bean that has to act once the proxy is up uses
`SurfLifecycle.onEnable`. surf-api's own handlers for `ProxyInitializeEvent` and
`ProxyShutdownEvent` run around the handlers of its dependencies: the enable handler runs right
after the `PostOrder.FIRST` handlers, where LuckPerms enables, and the disable handler right before
the `PostOrder.LAST` handlers, where it shuts down. The hooks of a surf plugin therefore find
LuckPerms running. `ProxyInitializeEvent` handlers at `PostOrder.FIRST` and `ProxyShutdownEvent`
handlers at `PostOrder.LAST` do not find the plugin's beans enabled; every other handler of the two
events does, including a plugin's own handlers at `PostOrder.NORMAL`.

A failure in the enable handler, for example a throwing `onEnable` hook of surf-api's root context,
shuts the proxy down: Velocity only logs the exception of an event handler and would otherwise open
for players with surf plugins loaded but not enabled. The handler calls `ProxyServer.shutdown()`,
which runs on a thread of its own, and then stays suspended. Velocity waits for the event before it
binds its port, so the proxy never accepts a player. Velocity's shutdown ends the process with exit
status 0. A single plugin whose enable fails is disabled and closed again, and the others continue.

`SurfEventHandlerBeans` in the core implementation registers the event bus listeners on every
platform. The standalone runtime has no plugin contexts, so `SurfApiStandaloneBootstrap.enable`
registers the beans of the root context, which hosts the application, before its `onEnable` hooks,
and `shutdown` unregisters them before the `onDisable` hooks. A failing enable unregisters them as
well. Microservices adopt their context through `SurfApiStandaloneBootstrap.adopt` and take the same
path. `CommandApiCommandBeans` registers the commands on Paper and Velocity, which run CommandAPI;
Minestom registers its own `CommandAPICommand` and `CommandTree` beans. On Paper,
`PlaceholderExpansionBeans` registers the `@PlaceholderExpansion` beans with the placeholder plugins
in the same step and unregisters them on disable.

On every platform, the runtime unregisters a plugin's `@SurfEventHandler` beans before the plugin's
disable hooks run, so that no event fired from then on reaches a handler while the hooks tear down
the beans it depends on. A failure to unregister is logged and does not stop the hooks. On Paper,
`PaperSpringRuntime` does the same when the enable fails and in `closePlugins`, in the step that
closes the packet handler owner below. `VelocitySpringRuntime` unregisters in the plugin's disable,
which a failed enable also runs, and in `closePlugins`. `PluginManagerImpl` on Minestom unregisters
in the plugin's disable, which a failed enable also runs, ahead of the hooks; the plugin's event
nodes and commands still go after them. `SurfApiStandaloneBootstrap` unregisters first in
`shutdown` and when the enable fails. A dispatch that began before the unregistration can still
call the handler.

Packet handlers on Paper belong to an owner that the runtime creates for each plugin context. The
plugin context holds a `SurfPaperPacketListeners` bean bound to that owner, and the plugin's
`@PacketHandler` beans register on it in the enable phase, next to the `@SurfEventHandler` beans.
Raw handlers are rejected for plugins. On disable, and when the load or the enable fails, the
runtime closes the owner before the disable hooks: the owner refuses further registrations, its
handlers are removed, and the runtime waits at most ten seconds for the handlers that are running,
which would otherwise outlive the beans they belong to. `closePlugins` takes the same path. The
wait runs on the lifecycle thread, never on a Netty event loop. A repeated close waits again for
the handlers that were still running. surf-api's own `@PacketHandler` beans register on a root
owner that accepts raw handlers, in the root context's enable phase and before the channel
injector starts, and close before the root's disable hooks.

surf-api registers commands in the enable phase, before the `onEnable` hooks run. A command is
either a bean that extends `CommandAPICommand` or `CommandTree`, or a `CommandRegistrar` bean that
calls the existing DSL in `register()`. Suspending executors run in the declaring plugin's scope on
Paper and in the shared surf-api scope on Velocity and Minestom, unless a `scope` argument is
passed; see [Scopes](#scopes). A plugin with commands declares CommandAPI as a dependency with
join-classpath: Paper does not pass CommandAPI's classes on through surf-api, so without it the
plugin cannot load its command classes. The Gradle plugin adds that dependency.

## NATS

The NATS Gradle plugin generates a suspending interface for every service in a `.proto` contract.
A class annotated with `@NatsService` implements one or more of them; `@NatsService` is
meta-annotated with Spring's `@Component`, so the class needs no further stereotype:

```kotlin
@NatsService
class ShopRpcImpl(private val economy: EconomyApi) : ShopRpc {
    override suspend fun buy(request: BuyRequest): BuyResponse = TODO()
}
```

A bean post-processor in each plugin context registers the bean's final Spring proxy for every
generated service interface it implements; `@NatsService(ShopRpc::class)` narrows the set. A class
annotated with `@NatsService` that implements none fails the start. `@NatsListener` methods are
found on any bean. Registration happens in the enable phase. When a context closes, its handlers
drain and unregister before its dependencies close.

Further behavior is a separate annotation rather than an attribute of `@NatsService`, so the
annotation stays small as features are added. `@NatsTransactional` marks a microservice handler
whose database writes, deduplication claim and stored reply commit atomically through
`AtomicOperations`. The semantics come from surf-microservice's reliability module, which
registers its interceptor through the internal `NatsServiceInterceptorProvider` (`@InternalNatsApi`,
no extension point for consumers); the start fails without that module.

A consumer injects a generated service interface directly to call the remote service:

```kotlin
@Service
class ShopFacade(private val shop: ShopRpc)
```

surf-api registers a service proxy for every generated service interface that a bean of the context
asks for. The proxy is created on first use, so the connection still opens only on use. Service
proxies are registered as Spring `@Fallback` beans, so a bean of the same context that implements
the interface wins the injection without ambiguity.

A `@NatsService` bean is the exception. When a bean injects an interface that a `@NatsService` bean
of the same context implements, the local bean and the proxy could both satisfy the injection, and
the local call would skip other instances, JetStream and `@NatsTransactional` handling. The context
fails to refresh instead, with a message that names the requesting bean, the interface, the
`@NatsService` bean and the proxy. Inject the implementation class to use the local bean, or call
`NatsClient.service<T>()` to reach the remote proxy. The check sees a `@NatsService` bean by its
declared class: a `@Bean` method that declares the interface or another supertype as its return
type escapes it, and the local bean then wins.

The NATS connection is shared and reference-counted. It opens when the first plugin that uses NATS
starts and closes when the last one stops. The root context never connects by itself. The platform
modules are bundled into the surf-api plugin; see [Redis](#redis) for the activation rule.

What the integration in `surf-nats-spring` (package `dev.slne.surf.api.nats`) does per plugin:

- It registers a lazy `@Fallback` `NatsClient` bean. The client's name is the plugin's name in lower
  case with every other run of characters replaced by `-`; it is visible on the wire as the queue
  group of the plugin's listeners. Two plugins whose names normalize to the same client name fail.
  A plugin that needs another name declares a `NatsClient` bean of its own.
- A plugin uses NATS if it implements a service, has a `@NatsListener` bean or injects a client or a
  service proxy. Its client connects right after the context refreshes, before `onLoad`. A client or service proxy
  created later, through an `ObjectProvider` for instance, connects while it is created, which
  blocks the caller briefly.
- Services and listeners are registered after the `onEnable` hooks and stop accepting work before
  the `onDisable` hooks, so requests in flight finish while the plugin's beans still exist. The
  client drains and closes when the plugin's context closes. Beans created lazily after the enable
  phase are not registered.
- Service proxy detection reads constructor parameters, `@Bean` method parameters and injected fields and
  setters, including `ObjectProvider`, `Optional` and `Provider` wrappers. A programmatic `getBean`
  and collection injection find no service proxy.
- `@NatsListener` methods are found on the bean's own class, also behind a CGLIB proxy; a JDK proxy
  fails the start.

NATS is not available in Paper's bootstrap phase. The configuration is `nats/config.yml` in
surf-api's own data folder. While that folder holds no configuration, surf-api copies the
`config.yml` from the data folder of a separately installed surf-nats platform plugin, such as
`surf-nats-paper`, into it.

## Redis

The Redis platform integration ships inside surf-api's Paper and Velocity plugin jars and its
Minestom runtime rather than as separate plugins. The `infra/redis` jars arrive with Redisson and
its Netty already relocated, and without Redisson's `META-INF/spring.handlers`, `spring.schemas`
and `spring.tooling`, which name a handler class that relocation leaves out of the jar.

Activation follows use:

- Every plugin context holds a lazy `RedisApi` bean created with
  `ManagedRedisApi.create(pluginName, serializersModule)`, where the module merges the plugin's
  `SerializersModule` beans with `overwriteWith` in `@Order`. The merged module overrides the
  surf-api defaults and loses only to the UUID-as-string serializer, so a bean that returns
  `SurfPaperSerializerModule.all` does not fail the start. It is instantiated only when a bean of
  the plugin injects it.
  `ManagedRedisApi` is an `@InternalRedisAPI` sibling of `OwnedRedisApi`, the type of
  `RedisApi.create`: a bean cannot inject the managed instance as `OwnedRedisApi`, and the injected
  `RedisApi` has no lifecycle members. Spring finds a bean by its real class, so registering
  an `OwnedRedisApi` as the `RedisApi` bean would let consumers inject it, lifecycle included.
- The physical Redisson connection is shared between all `RedisApi` instances of the process and
  opens on first use.
- surf-api calls `freeze()` and `connect()` for a plugin's `RedisApi` right after the plugin
  context refreshes, on `Dispatchers.IO`. Everything is connected before `onEnable`.

Beans create sync structures and simple caches while the context refreshes, in a constructor,
a property initializer or a `@Bean` method:

```kotlin
@Service
class OnlineService(redis: RedisApi) {
    private val online = redis.createSyncSet<UUID>("online-players")
}
```

Creating a structure after `connect()` throws an exception instead of blocking.

`RedissonClient` and `RedissonReactiveClient` are registered as the guarded views that
`RedisApi.redisson` and `RedisApi.redissonReactive` return. They forward to the connected client. A
call before the plugin's context has connected, in a constructor or an initializer, or after the
plugin was disabled, throws an exception that says Redis is not connected.

The connection is made right after the context refreshes, before `onLoad`. A `RedisApi` requested
after that point, through an `ObjectProvider` for instance, fails instead of never connecting.
Redis is not available in Paper's bootstrap phase.

The Spring integration lives in `surf-redis-spring`, package `dev.slne.surf.api.redis`, which
surf-api's root scan covers. Its configuration is `redis/config.yml` in surf-api's own data folder,
seeded the same way as the NATS configuration from a surf-redis platform plugin's data folder, such
as `surf-redis-paper`.

`RedisInstance`, the process-wide networking, is `@InternalSurfApi`: Redis runs only inside a
surf-api runtime, never in a program that implements it itself. `RedisInstance`,
`RedisComponentProvider` and `RedisCredentialsProvider` are beans of the root context, declared by
`RedisBeans` in `surf-redis-spring`; the instance is lazy, so the networking starts only when a
plugin first uses Redis. surf-redis's static entry points, such as `RedisApi.create`, read them
through `surfBean`, so they work only while a root context is installed. The NATS factory behind
`NatsClient.create` is a root bean in the same way, declared by `NatsCoreBeans` in
`surf-nats-core` under surf-api's package, so every root that has surf-nats-core on its class path
finds it. Neither library looks anything up through `ServiceLoader` any more; surf-api uses it
only to find the `ContextContributor`s of a root that hosts an application. Microservices do not
use Redis, for the reasons in
[MIGRATION-4.0.md](../MIGRATION-4.0.md#why-microservices-do-not-use-redis).

A standalone application opts into Redis with `withSurfRedis()` in `surfStandaloneApi { }`, which
puts `surf-api-redis-spring` on its `api` configuration. The root context then finds
`RedisContextContributor` through `ServiceLoader`, and the beans of `RedisBeans` and
`RedisNetworking` through the scan of surf-api's package. A root context has no platform entry
point, so the contributor installs `RedisPlatform` from the data directory of the hosted
`StandaloneApplication`; it recognizes such a context by the contributor bean that the scan of
surf-api's package registered in it, which holds for an adopted context with a parent too. A plugin
context never holds it. The application's `RedisApi` is a bean of the root context, so
`RedisNetworking`, which runs its `onDisable` after every other hook of the root context,
disconnects it before it stops the networking. `surf-api-microservice-runtime` pins that it does
not contain `surf-api-redis-spring` with `checkNoRedisIntegration`.

## Microservices

A microservice is a Spring Boot application with a `@SpringBootApplication` main class whose
`main` calls `runMicroservice<App>(args)`. Spring Boot owns the launch, the lifecycle and the order
of the integrations.

- The Boot context is surf-api's root context and hosts the application in the same context
  (`SurfApiStandaloneBootstrap.adopt`): surf-api's package is scanned, every `ContextContributor`
  found through `ServiceLoader` contributes (config handles, NATS), and Boot scans the application.
  A `SmartLifecycle` bean in phase 0 runs the load and enable hooks and the phase listeners when the
  context starts and the disable hooks when it stops; a failing start shuts surf-api down first.
- `MicroserviceInfo(name, dataPath)` is a bean. The name comes from `SURF_MICROSERVICE_NAME`, then
  `spring.application.name`, then the class name without `Application`/`Microservice`. The runtime
  publishes it as `spring.application.name` and the data folder (`SURF_MICROSERVICE_CONFIG_DIR`,
  default `config`) as `surf.config-directory`, which the database and NATS read. The constructor
  rejects an invalid name. The bean switches the database and reliability auto-configurations on;
  the runtime auto-configuration keys on the internal `MicroserviceShutdown` bean, which only
  `runMicroservice` registers.
- NATS uses the same contributor as plugin contexts; the client is named after the microservice, and
  a `NatsClient` bean of the application wins over that fallback, which keeps a pre-4.0 client name
  (see the NATS client name in `MIGRATION-4.0.md`). `@NatsTransactional` service beans get the
  reliability module's interceptor through the internal `NatsServiceInterceptorProvider`; the
  stored replies belong to the microservice name.
- Health checks are Spring Boot `HealthIndicator` beans (`spring-boot-health`, no Actuator
  endpoint). Boot's own indicators are off by default (`management.health.defaults.enabled`). The
  `health` command and `microservicectl health` read the `HealthContributorRegistry`.
- The command channel (stdin, the Unix socket and `microservicectl`) starts after the hooks and
  stops before them. spark starts before them.
- The `exit` command closes the context from the main thread and exits with `0`; a failed start
  exits with `1`; a bean that closes the context with `SpringApplication.exit` sets the exit code
  from the `ExitCodeEvent`; a JVM signal closes the context in Spring Boot's shutdown hook. Boot's
  logging system is off (`LoggingSystem=none`) and log4j shuts down last through a Boot shutdown
  handler.
- The Gradle plugin sets the `Main-Class` of the shadow jar from the compiled classes: the single
  class with a `public static void main(String[])`, or `surfMicroservice { mainClass }`; none or
  several fail the build. The runtime is an `implementation` dependency, because `main` calls
  `runMicroservice`. The shadow jar merges `META-INF/services`, `META-INF/spring/*.imports` (line by
  line) and `META-INF/spring.factories` and `aot.factories` (per key, values joined with `,`). The
  surf-nats plugin adds `surf-api-nats-spring`.

## Database

The database library is built on Exposed with R2DBC and serves microservices only.

- `SurfDatabaseAutoConfiguration` (package `dev.slne.surf.database.spring`, listed in the jar's
  `AutoConfiguration.imports`) provides `DatabaseConfig`, `SurfMigrationRunner` and the
  `R2dbcDatabase`. `AtomicOperations` takes the `R2dbcDatabase`.
- `DatabaseConfig` is read once from `<surf.config-directory>/database.yml` (default `config`)
  with the `SURF_DATABASE_*` overrides, unless the application defines the bean. It is read
  through `ConfigHandles.open` and the handle is closed again, so it is not exposed as a
  `ConfigHandle` bean: the pool cannot be reconfigured while it runs, and saving a handle would
  write the overrides, the password included, into the file. The file is written without
  credentials, and a blank username fails the start.
- Every `MigrationSet` bean runs in `@Order` order before the `R2dbcDatabase` bean exists. The
  sets' checks and `ExposedMigration`s use the database before it is handed out. A failed
  migration fails the start and releases the pool. `ReliabilityMigrationSet` is the library's
  reliability schema; the module that uses `AtomicOperations` registers it.
- The runner supports named sets, per-set history tables, `{vendor}` locations,
  `baselineOnMigrate`, `failOnMissingLocations` and UTC sessions, on its own JDBC data source.
- The pool and the migration data source are not beans. Flyway and the R2DBC pool are relocated
  and Spring Boot's `spring-boot-r2dbc` module is absent, so Spring Boot's R2DBC and Flyway
  auto-configurations never match and none is excluded. Exposed and `r2dbc-spi` are unrelocated
  dependencies of the database jar; the bundled PostgreSQL R2DBC driver keeps its own package,
  because Exposed refers to its JSON codec.
- `R2dbcDatabase.retryingTransaction` runs the whole transaction again after a transient conflict:
  deadlock or serialization failure (PostgreSQL `40P01` and `40001`, MariaDB `1213`), and on
  MariaDB under REPEATABLE READ a row changed since the snapshot (`1020`, from
  `innodb_snapshot_isolation`). `Throwable.isTransientConflict()` exposes the check. Without an
  `isolation` argument it runs at the database's default level, so a configurer that sets
  `defaultR2dbcIsolationLevel` applies to it as well.
- A `SurfDatabaseConfigurer` that replaces `typeMapping` keeps the UTC type mapper: after the
  configurers ran, `DatabaseConnector` registers it on the replacement. It rejects a replacement
  that is not an `R2dbcRegistryTypeMapping`, because only a registry takes another mapper.
- Exposed's implicit retries are off: `SurfDatabaseAutoConfiguration` sets `defaultMaxAttempts = 1`,
  so a plain `suspendTransaction` runs its block once and a block with side effects outside the
  database never repeats unnoticed. Retries go through `retryingTransaction`. The setting is applied
  before the `SurfDatabaseConfigurer` beans, so a configurer can set `defaultMaxAttempts` back to
  Exposed's default of 3.
- The pool is r2dbc-pool. Defaults are `READ_COMMITTED`, UTC sessions and a lock timeout per
  pool (`pool.timeouts.lock-timeout-millis`, default 10 s, `SURF_DATABASE_POOL_LOCK_TIMEOUT_MILLIS`;
  MariaDB rounds it up to whole seconds). Flyway's connections keep the server default, so a
  migration waits for the locks of running transactions.
- r2dbc-pool is built from upstream sources with the patches in `vendor/r2dbc-pool-Patches`, because
  upstream had open connection leaks, connections shared by two borrowers and connections returned
  with an open transaction. The README there lists the patches and the declined upstream reports.
- `AtomicOperations` and `TransactionalInterceptor` are wired as beans and through the NATS
  post-processor.
- Integration tests run against MariaDB 12.3 and PostgreSQL 18.

## Build and distribution

- Spring Framework, `spring-boot`, `spring-boot-autoconfigure`, `kotlin-reflect` and
  `kotlinx-coroutines-reactor` ship inside the surf-api jar under their original package names,
  without spring-boot's logging integration (`excludeSpringBootLogging()`). Plugins see them
  through `joinClasspath` and compile against them with `compileOnly`. A plugin that bundles Spring
  fails its build.
- The Gradle plugins apply `kotlin("plugin.spring")` and enable `javaParameters`.
- Spring versions come from the Spring Framework BOM, which `surf-api-spring-api` exports as an
  `api` platform; `surf-api-bom` aligns the surf-api modules.
- Components are found by Spring's classpath scan; there is no generated bean index and no surf
  KSP processor.
- The Paper NMS version modules contribute beans only for the selected version. The Paper runtime
  resolves an `NmsVersion` in its bootstrap phase, the exact server version or else the newest
  older one, and registers it in the root bootstrap context. Each version module declares one
  `@Configuration` with `@ConditionalOnMinecraftVersion`, which the root scan evaluates against
  that bean before it registers the configuration. The configuration's `@ComponentScan` includes
  only `@NmsComponent` classes, which are no Spring stereotype, so the root scan of
  `dev.slne.surf.api` never registers a bean of another version. The configuration's `@Bean`
  methods only group the packet listeners and publish the scoreboard factory; every other bean is
  an `@NmsComponent` class with constructor injection, and the module holds no singleton
  `object`s that other beans reach statically.
- The Paper and Velocity plugin jars relocate jnats and the BouncyCastle it signs NKey challenges
  with to `dev.slne.surf.nats.libs` (`relocateNats()` in `buildSrc`) and leave out BouncyCastle's
  `libbc-*` native libraries, which JNI binds to the original class names; BouncyCastle then uses
  its Java implementation. The shadow jars of `infra/nats`, such as the microservice jar of
  `surf-api-nats-test-microservice`, apply the same relocation. Minestom has no surf-api plugin
  jar, so `io.nats` and BouncyCastle stay unrelocated on the server class path.
- The Paper plugin jar does not bundle Guava, Gson or `slf4j-api`; the server provides them.
- The api modules export neither Reactor Netty nor Netty. The Minestom and standalone runtimes ship
  only `netty-buffer` and `netty-common`, versioned by `netty-bom`, because packetevents links
  against `ByteBuf`; on Paper and Velocity the server's Netty is used.
- surf-api neither depends on DataFixerUpper nor relocates `com.mojang.serialization` or
  `com.mojang.datafixers`, so a plugin's DataFixerUpper references bind to the server's copy on
  Paper.
- Modules built on `core-convention` publish no `-all` (`shadowRuntimeElements`) variant to Maven,
  because a shaded copy would carry unrelocated Spring, Netty and Kotlin next to the consumer's
  own. `assemble` builds the Paper, Velocity and standalone runtime jars into `build/libs`.
  The explicit `shadow` publications of the `infra/` modules, such as `surf-api-redis-api`, publish
  their shaded jar.
- The `checkContextContributors` task of the Paper, Velocity and Minestom implementation modules,
  run by `check`, fails when the merged `META-INF/services` file of the shadow jar lacks the
  config, reflection, NATS or Redis `ContextContributor`; a missing one would only show as
  missing beans at startup.

## Rejected alternatives

| Alternative | Reason for rejecting it |
|---|---|
| A Spring Boot root context on Minestom | The root is the parent of every plugin context, so its auto-configured beans, such as the task executor, SSL bundles and the availability state, and its properties and profiles would reach every plugin. Boot also reconfigures logging and wants its own shutdown hook. After excluding what plugins must not see, only property binding, lifecycle and placeholder support remain, which surf-api does not use. |
| A Spring Boot root context in `SurfApiStandaloneBootstrap.bootstrap` | Boot's defaults (no circular references, no definition overriding, strict placeholders) would apply to the hosted application's own beans; `spring-boot` turns off log4j's shutdown hook JVM-wide; every standalone fat jar would need Spring registry merging; every test JVM would start a full Boot application. `adopt` already serves programs that want Boot. |
| Full Spring Boot in plugin contexts | Boot's logging switch (`LoggingSystem=none`) is JVM-wide, auto-configuration discovery can reach the jars of parent plugins, and the startup cost grows with the plugin count. Plugin contexts use Boot's conditions without it; see [Spring Boot conditions](#spring-boot-conditions). |
| Auto-configuration discovery from `.imports` files in plugin contexts | Paper's plugin class loader returns only the plugin's own jar from `getResources`, so discovery would behave differently per platform. `@ImportAutoConfiguration(classes = [...])` names the classes explicitly. |
| A property source per plugin, or `application.yml` | Plugin settings live in `@SurfConfig` classes; a second configuration mechanism would split them. `@ConditionalOnProperty` reads system properties and environment variables. |
| A provider's full context as the consumer's parent | Works for one dependency only and exposes the provider's internals, such as its `DataSource`. |
| A bean factory that delegates to several provider factories | Correct candidate resolution for generics, qualifiers and aliases amounts to a second DI implementation. |
| `@Service` on the exported interface | Spring's component scan only picks up concrete classes, so the annotation has no effect. |
| Spring Data JDBC repositories next to Exposed | A second mapping for every table, a shared transaction with Exposed that would first need proof, pessimistic locking without `SKIP LOCKED` or `NOWAIT`, conditional atomic updates and upserts only as SQL strings, and Exposed writes that bypass `@Version`. |
| jOOQ | The open-source edition supports only the latest database versions (MariaDB 11.5 and PostgreSQL 18 at the time of the decision), code generation needs a database during the build, and the team would learn a new API. |
| JDBC with virtual threads instead of R2DBC | Without Spring Data and jOOQ, the only remaining gain is Spring's `@Transactional`, which does not apply to suspending functions. Suspending code inside a transaction would need a thread-confinement workaround, and `AtomicOperations` would need a redesign. Exposed's Spring integration exists only for JDBC, but surf code does not need Spring transactions. |
| A `@SuspendTransactional` annotation | Depends on confining the coroutine to one thread; a `withContext` switch inside the method would silently leave the transaction. Obsolete with R2DBC. |
| Spring Cache backed by Redisson | No use case; `SimpleRedisCache` covers the existing needs. |
| The Redisson Spring Boot starter | Requires Spring Data Redis and references `org.redisson`, while surf relocates Redisson. |
| Spring Boot's Flyway auto-configuration | Supports one Flyway instance with one history table, defaults to `baselineOnMigrate=false`, does not enforce UTC sessions and manages an older Flyway (12.x) than the one in use (13.x). |
| Replacing Configurate with Spring configuration | Spring only binds values; see [Configuration](#configuration). |
| A KSP-generated bean index (the 3.x mechanism) instead of Spring's classpath scan | Spring scans the plugin jar itself; a generated index would be a second source of truth that the processor has to regenerate on every change and that goes stale when it does not. |
| Generating the main class at runtime | Paper loads the main class by name from the plugin jar, so the class must exist at build time. |
| Relocating Spring | Spring refers to its own classes by name in strings, `spring.factories` and `.imports` files, and plugins would have to compile against relocated annotations. |
| mccoroutine for plugin scopes and dispatchers | `SuspendingJavaPlugin` conflicts with surf's base classes owning the lifecycle, and the entity context and plugin scopes are surf code anyway. |
| Shipping DataFixerUpper with a corrected relocation | surf-api itself does not use it, so dropping the dependency and its API is cheaper than keeping its relocation correct for Paper, whose server ships its own copy. A plugin that needs DataFixerUpper declares it itself. |

## Verification on a real server

`local/paper-shared-bean-test` boots Paper 26.3 with surf-api and two test plugins and asserts the
following; the plain JVM tests of `surf-api-spring-impl` cover the same contracts in one class
loader:

- a consumer injects a provider's `@PluginApi` bean by constructor, and both see the same
  interface class; the provider's private beans stay invisible
- component scanning from a package both plugins share registers only the consumer's own classes
- the thread context class loader is the plugin's while its beans are created
- no context registers a JVM shutdown hook, and Spring logs through the server's SLF4J
- `@ConditionalOnPlugin` skips an adapter for a missing plugin without loading its class
- `@Configuration` classes get their CGLIB subclass inside Paper's class loader
- the phases run bootstrap, load and enable provider first, disable consumer first, and the export
  is destroyed once, by its provider
- a coroutine launched in `onLoad` outlives the load phase, and a suspending command starts in the
  declaring plugin's scope on the server thread
- a `@SurfConfig` class in a subfolder of the data folder is read through its `ConfigHandle`
- a disable hook can cancel and join a coroutine that waits for server thread work
- against Redis and NATS in Docker containers, a plugin that injects `RedisApi` and `RedissonClient`
  reads back a sync value and runs a Redisson command, and a plugin with a `@NatsService` calls its
  own service through a service proxy and receives a published event over the broker

The boot test also covers a component extending a missing plugin's class, a `@Bean` method of a
present plugin's API type, a bootstrap bean with a `@BootstrapComponent` dependency, and the
plugin proxy comparing equal to the instance. It fails on any context failure in the log.

`local/velocity-shared-bean-test` does the same on a Velocity proxy without Redis and NATS: the
constructor-injected export, private beans, the plugin instance, a main class whose constructor and
property initializer finished before its context was built, the logger bean, the thread context
class loader, `@ConditionalOnPlugin`, CGLIB configuration classes, the Velocity and surf event
listeners, the absence of JVM shutdown hooks, a command bean run from the console, and the phase
order.

Both boot tests download the server or proxy and three third-party plugins from pinned URLs with
checksums. A missing network, a moved release or a changed checksum aborts the test, which Gradle
reports as skipped; the Paper test also skips without Docker. Neither test belongs to `check`,
`test` or CI; run them by name.

Three properties of Paper and Kotlin shape the design:

- Paper's plugin class loader loads classes through the plugins it joins but returns `.class`
  resources only from the plugin's own jar. Spring reads the bytecode of a bean's interfaces as
  resources, so a plugin context resolves a missing `.class` resource through the class loader that
  defined the class.
- In the bootstrap phase a plugin cannot see Bukkit plugins, which is why a Paper plugin has a
  separate bootstrap context.
- Kotlin compiles a forwarding method for every interface default into each implementing class,
  which is why `onBootstrap` lives in an interface of its own.

### Verification gate

A change to the Spring integration, the packaging or the Gradle plugins is verified by the
following steps.

Before you begin:

- Start Docker. The Testcontainers integration tests, annotated with
  `@Testcontainers(disabledWithoutDocker = true)`, and the Paper boot test skip without it.
- Create `vendor/r2dbc-pool` and `vendor/LuckPerms` (`git submodule update --init --recursive`, then
  `cd vendor && ./gradlew applyPatches`). Without the first, the build fails; without the second,
  `surf-api-minestom-luckperms-impl` is not built.
- Allow network access: the boot tests download their server and plugins, and the Minestom example
  server downloads its libraries into `run/libraries/` when it starts.
- Behind a TLS-intercepting proxy on Windows, set
  `GRADLE_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT` and append
  `"-Psurf.bootTest.jvmArgs=-Djavax.net.ssl.trustStoreType=Windows-ROOT"` to the boot test
  commands in steps 4 and 5, which pass it to the test JVM and to the server process.
- Add `--no-daemon --max-workers=3` to every `./gradlew` command. `gradle.properties` turns on the
  daemon and parallel execution: on Windows a daemon that outlives the build keeps paperweight's
  mapped server jar locked, and more workers run enough compile and test processes next to the
  8 GB Gradle heap to exhaust the machine's memory.

Run the steps one after another, never two Gradle invocations in parallel:

1. Run the `buildSrc` tests:

   ```shell
   ./gradlew -p buildSrc test
   ```

2. Check the ABI dumps:

   ```shell
   ./gradlew checkKotlinAbi
   ```

3. Build everything with tests:

   ```shell
   ./gradlew --continue build
   ```

   Then read every `**/build/test-results/**/TEST-*.xml` and confirm that `failures`, `errors` and
   `skipped` are all `0`. A skipped test does not count as passed, because the Docker-gated tests
   skip silently.

4. Run the Paper boot test and confirm one passed test and no skipped one:

   ```shell
   ./gradlew :surf-api-paper-shared-bean-test:paperSharedBeanBootTest
   ```

5. Run the Velocity boot test and confirm the same:

   ```shell
   ./gradlew :surf-api-velocity-shared-bean-test:velocitySharedBeanBootTest
   ```

6. Build the Minestom example server and check its service file:

   ```shell
   ./gradlew :surf-api-minestom-example:shadowJar :surf-api-minestom-impl:checkContextContributors
   ```

   Copy `local/minestom-example/build/libs/surf-api-minestom-example-VERSION-all.jar` into an empty
   directory and start it there with `java -jar`. Replace `VERSION` with the version of the build.
   Confirm that the log shows `Example server started on port 25565`, type `stop`, and confirm
   `Example server stopped` with no `ERROR` line and no exception in the log.

7. Check the dumps and the plugin jars:
   - Read every deletion in `git diff HEAD -- '*.api'` and confirm that it is intended and has an
     entry in `MIGRATION-4.0.md`. This is a manual review: `checkKotlinAbi` compares the dumps with
     the compiled API, and no task reads `MIGRATION-4.0.md`.
   - Search `MIGRATION-4.0.md` by name for every removal the dumps cannot show, such as a
     declaration in a module without a dump or a reified `inline` function.
   - The `-all` jars of `surf-api-paper-impl` and `surf-api-velocity-impl` contain no entry under
     `io/netty/`, `reactor/netty/`, `net/megavex/`, `io/nats/` or `org/bouncycastle/`; the
     relocated copies live below `dev/slne/`.
   - The microservice jar of `surf-api-nats-test-microservice` contains no entry under `io/nats/`
     or `org/bouncycastle/`, and its `META-INF/services/java.security.Provider` names only classes
     below `dev.slne.surf.nats.libs.`.
