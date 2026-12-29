# Commands on Paper and Velocity

Both platforms use **upstream CommandAPI 12.0.0** — `dev.jorel:commandapi-paper-plugin` /
`commandapi-velocity-core` plus the Kotlin DSL artifacts, declared in `gradle/libs.versions.toml` as
`commandapi = "12.0.0"` (`commandapiplugin = "12.1.0"` for the plugin itself). The builders, the
argument base class, `CommandArguments`, `CustomArgument`, `ArgumentSuggestions` and the
`commandAPICommand` / `commandTree` / `subcommand` DSL all come from `dev.jorel.commandapi` — read
upstream's documentation for those. surf only adds the pieces below.

`platform/paper/api/build.gradle.kts` has `compileOnlyApi(libs.commandapi.paper)` and
`api(libs.commandapi.bukkit.kotlin)`; the Velocity module the equivalent pair. On Paper the
`dev.slne.surf.api.gradle.paper-plugin` Gradle plugin adds `CommandAPI` to the generated
`paper-plugin.yml` as a required server dependency with join-classpath, loaded before the plugin:
Paper does not pass CommandAPI's classes on through surf-api, so without it the plugin cannot load
its command classes.

Command beans - classes extending `CommandAPICommand` or `CommandTree`, and `CommandRegistrar`
beans - are registered in the plugin's enable phase by `CommandApiCommandBeans`
(`common/core/impl/.../core/server/spring/`). See the main skill's "Registering a command".

## Shared, in `surf-api-command-api` and `surf-api-command-upstream`

Both modules use the package `dev.slne.surf.api.command`. `surf-api-command-api`
(`common/command/api`) names no CommandAPI type and reaches every platform.
`surf-api-command-upstream` (`common/command/upstream`) is built against
`compileOnlyApi(libs.commandapi.core)`; only `surf-api-paper-api` and `surf-api-velocity-api`
export it. **On Minestom and standalone the `upstream` types do not compile; `CommandRegistrar` and
`CommandExceptionBuilder` do.**

| File | Holds |
| --- | --- |
| `command-api`: `CommandRegistrar.kt` | `fun interface CommandRegistrar { fun register() }` - a bean that registers commands in the enable phase; names no CommandAPI type, so Minestom uses it too |
| `command-upstream`: `SurfCommandUtil.kt` | `createException(message: ComponentLike)`, `failWithMessage(message)`, `failWithBuilder(builder)` — all `@JvmStatic` on an `object`; the two `fail*` functions return `Nothing` |
| `command-upstream`: `exception/WrapperCommandExceptionComponent.kt` | a `WrapperCommandSyntaxException` that keeps its `Component` in `component`; its Brigadier message comes from the platform's `CommandMessageFactory`, so the client sees the component |
| `command-upstream`: `exception/CommandMessageFactory.kt` | `@InternalSurfApi fun interface` turning a `Component` into the platform's Brigadier `Message`. A root bean on Paper (`BukkitTooltip.messageFromAdventureComponent`) and Velocity (`VelocityBrigadierMessage.tooltip`); Minestom and standalone have none, because they have no upstream CommandAPI |
| `command-api`: `builder/CommandExceptionBuilder.kt` | formats a parse failure: optional detail message, then `At position <cursor>: ` plus the last `CONTEXT_AMOUNT = 10` characters underlined and a `command.context.here` marker. `build()` uses `Colors.ERROR_PREFIX`; `build(prefix)` takes another |
| `command-upstream`: `args/SuspendArgumentHelper.kt` | `suspend CommandArguments.awaiting<T>(nodeName)` and `awaitingOrNull<T>(nodeName)` — `await()` a `Deferred<T>` stored as an argument value; `awaiting` errors with *"Argument … is missing"* |

`CommandExceptionBuilder` is the one piece both platforms' `MiniMessageArgument` share.

## Paper additions

`platform/paper/api/src/main/kotlin/dev/slne/surf/api/paper/command/`.

### Arguments (`args/`)

| Class | Shape |
| --- | --- |
| `MiniMessageArgument(nodeName, greedy = false, parser = miniMessage)` | `CustomArgument<Component, String>` over a `GreedyStringArgument` or `TextArgument`, parsed with `parser`; a `ParsingException` becomes a `CustomArgumentException.fromAdventureComponent(CommandExceptionBuilder(…).build())`. Pass `parser = stylingOnlyMiniMessage` for text players type: it leaves `<click>`, `<hover>` and every other non-styling tag as literal text. DSL: `CommandAPICommand.miniMessageArgument(nodeName, optional, greedy, parser) { }` and the `CommandTree` form |
| `AdventureCompoundBinaryTagArgument(nodeName)` | `SafeOverrideableArgument<CompoundBinaryTag, CompoundBinaryTag>`, `CommandAPIArgumentType.NBT_COMPOUND`, parsed through `SurfPaperNmsCommandArgumentTypesBridge` (`@NmsUseWithCaution`). DSL on `CommandAPICommand`, `CommandTree` and `Argument<*>` |
| `AsyncSignedMessageArgument(nodeName)` | `Argument<Deferred<SignedMessage>>`, `CommandAPIArgumentType.CHAT`, NMS-backed. Read it as `args.awaiting<SignedMessage>(nodeName)` inside a suspending executor — that is the whole point of the `Deferred` |
| `SuspendCustomArgument<T, B>(base, scope: CoroutineScope? = null)` | abstract `CustomArgument<Deferred<T>, B>`. Override `suspend fun CoroutineScope.parse(info: CustomArgumentInfo<B>): T`; `parseArgument` returns a `CoroutineStart.LAZY` `async` that runs on the first `await`, so tab completion, which parses the command line too, starts no work. It runs with the context of `scope` under a job of its own, so cancelling the plugin scope does not cancel a parse. A `CustomArgumentException` becomes a Brigadier exception. `null` means the declaring plugin's scope on the server thread, as for the suspending executors |

The documented usage of `AsyncSignedMessageArgument`, from its own KDoc:

```kotlin
asyncSignedMessageArgument("message")
playerExecutorSuspend { sender, args ->
    val message = args.awaiting<SignedMessage>("message")
    server.sendMessage(message, ChatType.CHAT.bind(sender.displayName()))
}
```

### Suspending executors (`executors/SuspendCommandExecutors.kt`)

`typealias CoroutineScopeProvider = () -> CoroutineScope`. Eight extensions on
`BukkitExecutable<*>`, each wrapping the upstream non-suspending executor of the same name:

```
anyExecutorSuspend  playerExecutorSuspend  entityExecutorSuspend  consoleExecutorSuspend
commandBlockExecutorSuspend  proxyExecutorSuspend  nativeExecutorSuspend  remoteConsoleExecutorSuspend
```

Each takes `scope: CoroutineScopeProvider = callingPluginCommandScope()` and a
`suspend CoroutineScope.(S, CommandArguments) -> Unit`. An overload takes a `scope: CoroutineScope`
instead of the provider. `callingPluginCommandScope()` is `@InternalSurfApi`; you only meet it as
the default. The default scope is the **declaring plugin's** coroutine scope with its main
dispatcher, and the plugin cancels it. An executor runs on the dispatcher of its sender: for an
`Entity` sender, a `Player` included, that is `dispatchers.entity(sender)`, because on Folia and
SurfCanvas the global region that runs `main` owns no player. An executor of any other sender,
such as the console or a command block, runs on `main`, and so does a `SuspendCustomArgument`.
The executor resumes on that dispatcher after every suspension point, so it needs no `withEntity`
to get back. Once the entity is removed, for example when the player quits, the next resumption
cancels the executor; work that has to finish after the player left runs in
`withContext(NonCancellable)` or on a dispatcher that is not bound to the entity. The declaring
plugin is the one that provides the first class on the stack outside
`dev.slne.surf.api.paper.command.` and outside CommandAPI, determined when the command is declared;
the scope itself is resolved on first execution. No plugin class on the stack fails the declaration
with *"No plugin declares this command: no plugin class is on the stack"*. To run elsewhere,
whatever the sender, pass a scope, for example an injected `CoroutineScope`, which starts on
`Dispatchers.Default`:

```kotlin
playerExecutorSuspend(scope) { player, args -> … }
```

`launchCommandExecutor` rethrows `CancellationException` and routes everything else to
`handleCommandFailure`, which is not inline, so plugin bytecode only calls it. It sends the message
of a `WrapperCommandSyntaxException` or `CommandSyntaxException` to the sender (rethrowing when
there is none) and otherwise logs *"Failed to execute command"* and sends
`text("Failed to execute command", Colors.ERROR)`.

### Requirements

surf-api adds no requirement helper. Declare a requirement with CommandAPI's synchronous
`withRequirement { sender -> … }`; it runs on every command-tree send and every execution, so keep
it cheap and free of suspending work. Load slow data ahead of time and read the cached value in
the requirement, and call `Player.updateCommands()` after the value changed.

### Other helpers (`util/`)

`awaitAsyncPlayerProfileOrNull(nodeName)` / `awaitAsyncPlayerProfile(nodeName)` await a
`CompletableFuture<List<PlayerProfile>>` argument and return its first profile, unwrapping a
`RuntimeException` to its cause. The `OrNull` form returns `null` for an absent argument and for an
empty profile list; the other throws `IllegalStateException` in both cases.
`PlayerProfile.idOrFail()` and `PlayerProfile.idOrThrow()` for the UUID live in
`dev.slne.surf.api.paper.util` (`player-profile-util.kt`), not in `command/util`. Inside a command,
use `idOrFail()`: a profile without an id fails the command through
`SurfCommandUtil.failWithMessage` with an error message naming the profile. `idOrThrow()` throws
`IllegalStateException` and belongs in non-command code.

## Velocity additions

`platform/velocity/api/src/main/kotlin/dev/slne/surf/api/velocity/command/` — the CommandAPI
additions are two files; the files beside them belong to the DSL of the main skill.

- `args/MiniMessageArgument(nodeName, greedy = false, parser = miniMessage)`: a plain
  `Argument<Component>` over `StringArgumentType.string()`, or `greedyString()` with `greedy`, with
  `CommandAPIArgumentType.PRIMITIVE_TEXT` or `PRIMITIVE_GREEDY_STRING`, parsing with `parser`
  (the configured `miniMessage` instance by default) and reporting a `ParsingException` through
  `VelocityBrigadierMessage.tooltip(CommandExceptionBuilder(…).build())`. DSL functions on
  `CommandAPICommand` and `CommandTree`. CommandAPI does not treat a greedy
  `MiniMessageArgument` as greedy, so it does not check that the argument is last.
- `args/SuspendCustomArgument<T, B>`: same idea as Paper's but built on
  `Argument<Deferred<T>>(base.nodeName) { base.rawType }`, with its own nested
  `CustomArgumentInfo(sender: CommandSource, previousArgs, input, currentInput: B)` class that
  has the meaning of Paper's and Minestom's (`input` raw text, `currentInput` parsed base value), a
  `SuspendArgumentSuggestions` inner class for suspending suggestions, and
  `stringCollectionSuspend(…)` to adapt one. Suggestions start a coroutine per request in the
  argument's `scope`. `parseArgument` returns a lazy `Deferred` that starts on its first `await`,
  under a job of its own, so tab completion starts no parse and cancelling `scope` does not cancel
  one. The internal `SuggestionRequests` registry keeps one pending request per command
  source: a request for a different input cancels the source's earlier futures, and the
  `SuggestionDisconnectListener` in `surf-api-velocity-impl` cancels them when the player
  disconnects. Cancelling a future cancels its coroutine, so a provider must stay cancellable.
- `executors/SuspendCommandExecutors.kt`: `anyExecutorSuspend`, `playerExecutorSuspend`,
  `consoleExecutorSuspend` on `VelocityExecutable<*>`, each taking
  `scope: () -> CoroutineScope = { defaultScope }`, with an overload that takes a
  `scope: CoroutineScope`. There is no plugin-scope extraction here: `defaultScope` is a
  module-level `CoroutineScope(Dispatchers.IO.limitedParallelism(16) + SupervisorJob() +
  CoroutineName("Velocity Default Command Executor Scope") + handler)`. Failure handling mirrors
  Paper's.

Velocity has no entity/command-block/proxy/native executors (Velocity has no such senders) and no
NMS-backed arguments.
