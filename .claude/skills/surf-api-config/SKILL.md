---
name: surf-api-config
description: Use when touching surf-api configuration or environment variables - declaring a config file with @SurfConfig and injecting ConfigHandle, reading one statically with configHandle or by surfConfig, opening any file with ConfigHandles.open, loading/saving/reloading or validating a reload, editing or updating a config, choosing a config path or file name, adding a Configurate TypeSerializer as a @SurfConfigSerializer bean, choosing between applyToAll and @SurfConfig(serializers), making a config lazy or calling ConfigHandle.load, using the constraint annotations (@Range, @NotBlank, @MinSize, @Namespace, ...) or the helper types (ConfigDuration, IntOr, BooleanOrDefault, StringOrDefault), writing a versioned ConfigMigration or a ConfigMigrations bean, reading an environment variable through env/EnvironmentVariables or a property delegate, or diagnosing LoadConfigException, SerializationConfigException, SaveConfigException, a "@SurfConfig path" failure, "No running context holds the config handle", MissingEnvironmentVariableException and InvalidEnvironmentVariableException.
---

# surf-api configuration and environment variables

Every claim below comes from `common/config/api/src/main/kotlin/dev/slne/surf/api/config/`,
`common/config/impl/src/main/kotlin/dev/slne/surf/api/config/impl/` and
`common/config/api/src/main/kotlin/dev/slne/surf/api/config/environment/`. Read those files when in
doubt; they are the only source of truth.

Configuration is its own pair of modules, `surf-api-config-api` and `surf-api-config-impl`. You do
not name them: every published coordinate that carried these types re-exports them, so a build file
that depends on `surf-api-core`, `surf-api-paper`, `surf-api-minestom`, `surf-api-velocity` or
`surf-api-standalone` resolves them unchanged.

The environment-variable api lives in the same module, under `config/environment/`. It shares no
type with the config classes - it reads `System.getenv` with typed delegates - but it is the same
job from a user's point of view.

## The library underneath

Configs are Sponge **Configurate**, via GeyserMC's fork pinned in `gradle/libs.versions.toml`
(`configurate = "4.3.0"`, modules `org.geysermc.configurate:configurate-yaml`,
`configurate-jackson`, `configurate-extra-kotlin`), served by
`https://repo.opencollab.dev/maven-releases/`. The core, Jackson and Kotlin packages are still
`org.spongepowered.configurate.*`, so Configurate's own annotations are what you write:
`@ConfigSerializable`, `@Comment`, `@Setting`, `@Required`, `@Matches`. Only the YAML loader moved,
to `org.geysermc.configurate.yaml`.

surf-api adds four things on top: a loader preset (YAML block style with comments, or Jackson JSON),
serializer beans (`@SurfConfigSerializer`), versioned migrations, and the `@SurfConfig`
integration that turns a config class into an injectable `ConfigHandle`.

Every property of a config class needs a default - the defaults are what gets written to a fresh
file. Keys in the file are **lower-case-dashed**, not camelCase: `maxPlayers` becomes
`max-players`. That is Configurate's default naming scheme from `ObjectMapper.factoryBuilder()`;
override a single key with `@Setting("my-key")`.

## Declaring a config in a plugin: `@SurfConfig`

A plugin declares a config file by annotating its `@ConfigSerializable` class with `@SurfConfig`,
and its beans inject `ConfigHandle<C>`:

```kotlin
@ConfigSerializable
@SurfConfig("data/shop.yml", migrations = [ShopV1::class, ShopV2::class])
data class ShopConfig(val discount: Double = 0.0)

@Service
class ShopPricing(private val config: ConfigHandle<ShopConfig>) {
    fun price(base: Double) = base * (1 - config.value.discount)
}
```

What `@SurfConfig(path, migrations, versionKey, lazy, serializers)` means:

- `path` is relative to the plugin's data folder, may contain subfolders, and must stay inside it.
  Its extension picks the format, case-insensitively: `.yml` or `.yaml` for YAML, `.json` for JSON.
- `migrations` run in order; a migration's version is its position in the array, starting at 1, so
  only ever append. Each entry is a Kotlin `object` or a class with a constructor without
  parameters. A `ConfigMigrations<C>` bean replaces the array with explicit versions and lambdas;
  both together fail the start. See `references/migrations.md`.
- `versionKey` names the root-level key of the stored version. Empty, the default, leaves it to
  a `ConfigMigrations<C>` bean or to `_config_version`; a key in both places fails the start.
- `lazy = true` reads the file on the first access to the handle (`value`, `load()`, `reload`,
  `edit`, `update`, `save`) instead of while the context starts. A failing load throws the usual
  `LoadConfigException` / `SerializationConfigException` to that caller and is retried on the next
  access. The declaration itself (path, version key, migrations, serializers) is still validated
  at the start.
- `serializers` names `@SurfConfigSerializer` beans that apply to this file first. See
  "Serializers" below.
- `@SurfConfig` also works as a meta-annotation: a custom annotation that carries
  `@SurfConfig("path")` can go on the config class instead.

How it is wired (`impl/handle/SurfConfigContributor.kt`, `impl/handle/SurfConfigFile.kt`,
`manager/SpongeConfigHandle.kt`):

- surf-api finds `@SurfConfig` classes in the plugin's own jar, the same way the component scan
  does, and registers one singleton `ConfigHandle<C>` per class, with the class as its exact type
  argument. The config class itself is not a bean and must not be a Spring component.
- `SurfConfigFile.kt` resolves the path, the format and the migrations,
  `impl/serializer/PluginConfigSerializers.kt` the serializers; the handle reads the file through
  `SpongeConfigManager.open`.
- The file is read, migrated and written back with its defaults while the plugin's context starts,
  unless the config is lazy. A broken file of an eager config, a bad path, an unconstructible
  migration or a named serializer that is no bean fails the plugin's start, not its first use.
- Every plugin context gets this integration, and so do the standalone runtime and microservices.

`ConfigHandle<C>` (`config/ConfigHandle.kt`):

| Member | Effect |
| --- | --- |
| `value` | the current configuration; loads the file first if it is not loaded yet |
| `load()` | reads the file if it is not loaded yet, otherwise returns the value; idempotent |
| `reload(validate = {})` | read the file into a candidate, migrate it in memory, install it once `validate` returns; writes the file only when a migration ran; a throwing `validate` leaves value and file untouched; on an unloaded handle it loads the file as `load()` does and stays unloaded when `validate` throws |
| `edit { }` | change a copy of the value as receiver, then save and install the copy; for classes with `var` properties |
| `update { it.copy(...) }` | replace the value with the result, save, return it; for immutable classes |
| `save()` | write the current value to the file |
| `close()` | reject every further call except `value`; `@SurfConfig` handles close with their context |

`edit`, `update` and `save` check the value before they write: they serialize it and read it back,
so its constraints and the post-processors (`@PostProcess`) of its class run as on a read, and its
serializers must be able to read what they just wrote. A violation throws a
`SerializationConfigException`, a file that cannot be written a `SaveConfigException`, and either
leaves the in-memory value and the file as they were. An exception thrown by the `edit` block does
the same. The `edit` copy is made the same way, so state the file does not store is reset in it.

`load`, `reload`, `edit`, `update`, `save` and `close` run one at a time, so concurrent first
accesses read the file once. Once loaded, `value` is not locked: it returns whatever the last load,
`reload`, `edit` or `update` installed. `edit` changes a copy, so readers never see a change in
progress. A handle closed before it loaded rejects `value` as well.
Read `config.value` where you use it instead of caching the data class; that is why beans inject the
handle and not `C`.

Every failure a handle reports is a `ConfigException` (`config/ConfigException.kt`, sealed):
`LoadConfigException` for a file that cannot be read or migrated, or written while it opens,
`SerializationConfigException` for a file or value that does not match its class, and
`SaveConfigException` for a file that cannot be written after it opened. Misuse, such as a closed
handle, throws `IllegalStateException`.

## Reading a config outside a bean

Code that is not a bean reads a `@SurfConfig` class statically (`config/ConfigAccess.kt`):

```kotlin
object ShopPrices {
    private val config by surfConfig<ShopConfig>()

    fun price(base: Double) = base * (1 - config.discount)
}

val handle = configHandle<ShopConfig>()
```

- `by surfConfig<C>()` returns the handle's current value on every read; `configHandle<C>()`
  returns the handle.
- The owning context is found through `C`'s class loader: `SurfConfigContributor` registers each
  plugin context in `SurfConfigContexts` (`@InternalSurfApi`) before its refresh and removes it on
  close. Among the active contexts whose loader sees `C`, the one holding the handle bean the
  contributor registered for `C` wins; other `ConfigHandle<C>` beans are ignored. Two such
  contexts fail the lookup with "has a config handle in more than one context".
- It works from the plugin's bean constructors on: during the refresh, the handle is created on
  demand.
- Before the context exists and after it closed: `IllegalStateException` "No running context holds
  the config handle of …; its plugin's context has not started yet or is closed". A class without
  `@SurfConfig`: "… is not annotated with @SurfConfig".
- The delegate caches the handle with its context and resolves it again once that context is
  inactive, so a restarted plugin reads its new handle.

## Opening any file: `ConfigHandles`

For files whose path is known only at runtime, files read before a plugin's context exists (a
Spring `Condition` evaluated during the component scan) and libraries that are not beans (`infra/nats/.../NatsConfig.kt`,
`infra/redis/.../RedisConfig.kt`, `DatabaseConfig.load`):

```kotlin
ConfigHandles.open<ReportConfig>(folder.resolve("reports.yml")).use { handle ->
    render(handle.value)
}

ConfigHandles.open(
    path,
    format = ConfigFormat.JSON,
    migrations = configMigrations<ReportConfig> { version(1, RenameTitle) },
)
```

- Without a `format`, `.json` opens as JSON and any other extension as YAML; an explicit
  `ConfigFormat` overrides the extension.
- The folder is created; the file is read, migrated and written back with its defaults right away.
- The caller owns the handle and closes it. Nothing tracks it by class; there is no global registry.
- The serializers are the `serializers` argument, then surf-api's root defaults, read from the root
  context; surf-api's root context must be running, and on Paper that rules out the bootstrap
  phase. A plugin's `@SurfConfigSerializer` beans never apply here.

## Serializers

Serializers are beans: a class implementing Configurate's `TypeSerializer<T>` or
`ScalarSerializer<T>` and annotated `@SurfConfigSerializer` (`config/serializer/`), which is
meta-annotated with `@Component`. surf-api never creates them, so they may inject other beans.

```kotlin
@SurfConfigSerializer
class PriceSerializer : ScalarSerializer<Price>(Price::class.java) {
    override fun deserialize(type: Type, obj: Any): Price = Price.parse(obj.toString())

    override fun serialize(item: Price, typeSupported: Predicate<Class<*>>): Any = item.toString()
}
```

- The serialized type is `type()` of a `ScalarSerializer`, else the type argument of the
  `TypeSerializer` supertype, generics included (`TypeSerializer<List<Price>>` is for
  `List<Price>`). `@SurfConfigSerializer(type = Price::class)` names it when it cannot be resolved.
- `applyToAll = true` (default): applies to every config of the context it is a bean of - in a
  plugin, to the plugin's configs; in surf-api's root context, to every config of every plugin and
  to `ConfigHandles.open`. `applyToAll = false`: only to configs that list it in
  `@SurfConfig(serializers = [...])`.
- Priority per file, first match wins: `@SurfConfig(serializers)` > the plugin's `applyToAll`
  serializers > the object mapper for `@ConfigSerializable` classes > the root defaults. A plugin
  serializer for `UUID` replaces surf-api's within that plugin. A plugin's serializers never reach
  another plugin.
- Two serializers for the same type on one level fail the start, naming both classes. Within a
  level the serializer for a subtype is asked before one for its supertype.

The root defaults cover Adventure `Component` (MiniMessage), `Key`, `TextColor`, enums, `UUID`,
`Regex`, `Pattern`, `URI`, `URL`, `Path`, `File`, `LinkedList`, maps (fault-tolerant) and the surf
helper types. Paper adds `NamespacedKey`, `Material`, `ItemStack`, `Location`, `ConfigLocation`,
every Bukkit registry type and a `ConfigurationSerializable` catch-all, which also stores a
`Location` in Paper's form (`world_key`, `x`, `y`, `z`, `yaw`, `pitch`). A `Location` resolves its
world while it is read, so an eager config, loaded before any world exists, holds a
`ConfigLocation` with the same keys, which resolves the world in `toLocation()`.
A class that is both `@ConfigSerializable` and `ConfigurationSerializable` goes through the object
mapper, not the catch-all. A `@ConfigSerializable` enum skips the object mapper and is read by the
enum serializer.

Full list, type resolution, generic types and how surf-api adds a root default:
`references/serializers.md`.

## Constraints and helper types

Validation is declarative, on the field: `@field:Range(min = 0.0, max = 1.0)`,
`@field:NotBlank`, `@field:MinSize(1)`, `@field:Namespace("minecraft")` and ~20 more in
`config/constraints/`. A violated constraint throws `SerializationException` during load, which
surfaces as `SerializationConfigException`; `edit`, `update` and `save` run the same check before
they write. A constraint on a type none of its factories covers fails the load too, naming the
annotation and the type.

`config/type/` holds the three-state scalars: `ConfigDuration` (`"30s"`, `"5m"`, `"2h"`, `"1d"`),
`DurationOrDisabled`, `BooleanOrDefault`, `StringOrDefault`, `IntOr.Default` / `IntOr.Disabled`,
`DoubleOr.Default` / `DoubleOr.Disabled`. They all read as a literal value or the words `default` /
`disabled`, and resolve with `or`:

```kotlin
val retries = config.value.maxRetries or 3
```

Per-annotation and per-type detail: `references/constraints-and-types.md`.

## Migrations

With `@SurfConfig`, list them in `migrations`; the first entry upgrades to version 1. For explicit,
sparse versions and lambdas, declare a `ConfigMigrations<C>` bean instead, or pass one to
`ConfigHandles.open`:

```kotlin
@Bean
fun libraryMigrations() = configMigrations<LibraryConfig> {
    version(1, RenameServerVersionMigration)
    version(4) { node -> node.node("deprecated-field").raw(null) }
}
```

They run when the file opens and on every reload, lowest version first, and the reached version is
stored under `_config_version` unless `@SurfConfig(versionKey = …)` or the builder's
`versionKey(…)` names another. A file that has no version field counts as `-1`, so **every**
migration runs the first time such a file is loaded. Details: `references/migrations.md`.

## Environment variables

Separate API, no schema: `env` (a process-wide `EnvironmentVariables`) in
`config/environment/`. Direct reads resolve immediately, delegates lazily on first access and take
the variable name from the property name as written:

```kotlin
object ServiceEnvironment {
    val DATABASE_HOST by env.requiredNonBlank()
    val DATABASE_PORT by env.intOr(5432) { requireIn(1..65535) }
    val DATABASE_PASSWORD by env.requiredSecret()
    val API_BASE by env.required().named("API_BASE_URL")
}
```

Each typed family reads three ways: required `int(name)`, optional `optionalInt(name)` and
defaulted `intOr(name, default)`; the delegates drop the name. Every typed read and delegate takes
`sensitive`, except the boolean family.

Missing required value, unparsable value and failed validation each throw their own subclass of
`EnvironmentVariableException`. `env` reads **only** `System.getenv`, never a `.env` file.
Converters, the validation DSL, the `sensitive` flag and the exact missing/blank/unparsable
behaviour: `references/environment-variables.md`.

## Traps

- **Plugin serializers stay in the plugin.** `ConfigHandles.open` and other plugins never see a
  plugin's `@SurfConfigSerializer` beans; pass instances to `ConfigHandles.open(serializers = …)`.
- **A supertype serializer shadows.** A plugin serializer for `Key` also catches `NamespacedKey`
  fields, because the plugin level is asked before the root defaults. Serialize the exact type.
- **Lazy failures surface late.** With `lazy = true` a broken file fails the first `value` read,
  which may be deep inside a command or listener. Call `load()` where a failure should surface.
- **Reload swaps the instance.** `ConfigHandle.reload()`, `edit { }` and `update { }` install a
  new `C`; anything that cached the old one keeps stale data. Read `handle.value` or a
  `surfConfig` delegate at the point of use.
- **`ConfigHandle.edit` always saves.**
- **Static access needs a running context.** `configHandle<C>()` and `surfConfig<C>()` fail before
  the plugin's context starts and after it closes. A Spring `Condition` runs during the component
  scan, before that: open the file with `ConfigHandles.open` there.
- **Migrations in one place.** `@SurfConfig(migrations = …)` and a `ConfigMigrations<C>` bean
  together fail the start. Name the `@Configuration` class differently from its `@Bean` method.
- **Path failures name the class.** `SurfConfigFile` rejects a path with
  "`@SurfConfig path '…' of … must be relative`", "`… leaves the data folder …`" or
  "`… must end in .yml, .yaml or .json`"; a migration that cannot be created fails with
  "`Migration … of … must be an object or have a constructor without parameters`". A plugin without
  a data folder fails with "`… declares @SurfConfig classes …, but has no data folder`".
- **Dashed keys.** Migrations and raw `node.node(...)` paths use `max-players`, never `maxPlayers`.
- **`_config_version`.** The default version key is `ConfigMigrations.DEFAULT_VERSION_KEY`,
  `"_config_version"`, a single root-level key.
- **Maps swallow bad entries.** The default `MapSerializer` logs and skips an invalid entry instead
  of failing the load. Annotate the type `@ThrowExceptions` when you want the failure.
- **Defaults are written on open, not on reload.** Opening re-serializes and saves, so unknown keys
  you hand-wrote stay, but every default appears in the file (`shouldCopyDefaults(true)`). A
  reload without a migration leaves the file untouched. A reload of an emptied file keeps the
  current value and logs a warning; it never falls back to the defaults.
- **Configurate is relocated.** surf-api's jars load Configurate from
  `dev.slne.surf.api.libs.configurate`, and the surf-api Gradle plugins relocate a plugin's
  references the same way. A config class whose annotations still name
  `org.spongepowered.configurate` fails to open with a `LoadConfigException` listing them; build
  the plugin with the Gradle plugin.
- **JSON has no comments.** `@Comment` is silently lost in a JSON file.
- **Failures are unchecked.** A file that cannot be read or migrated throws
  `LoadConfigException`, a file or value that does not match its class throws
  `SerializationConfigException`, and a file that cannot be written after it opened throws
  `SaveConfigException`. All three extend `ConfigException`, and no Kotlin signature declares them.
- **No runtime, no config.** Opening a file reads the default serializers from surf-api's root
  context. Without a running platform runtime that fails with "surf-api's root context has not been
  started yet …".

Build setup for a module that uses configs: `surf-api-build`. Injecting the handle and the beans
every plugin context provides: `surf-api-components`.
