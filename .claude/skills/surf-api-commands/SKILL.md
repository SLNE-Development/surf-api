---
name: surf-api-commands
description: Use when working on surf-api commands - choosing between `CommandAPICommand` and `CommandTree`, adding or changing an argument under `command/argument/` or a `*Argument` DSL function, writing a parser or a suggestion provider (`ArgumentSuggestions`, `SafeSuggestions`, `SuggestionsBranch`), reading values out of `CommandArguments` in an executor, picking an executor or a suspending executor, declaring permissions or requirements, registering a command as a bean or through a CommandRegistrar, unregistering a command on Minestom, Paper or Velocity, writing a command of a microservice or its console, or tracking down a `CommandValidationException`, a "no executable paths" or "conflicting arguments" failure or a command that does not appear for a player.
---

# surf-api commands

**Two different command stacks wear the same names.** Know which one you are in before you write a
line.

| | Minestom | Paper and Velocity |
| --- | --- | --- |
| `CommandAPICommand`, `CommandTree`, `Argument`, `CommandArguments` come from | this repository: `platform/minestom/api/src/main/kotlin/dev/slne/surf/api/minestom/command/` (~40 files) | the upstream **CommandAPI 12.0.0** artifacts `dev.jorel:commandapi-*` |
| surf's own code | the whole stack: builders, 40+ argument types, parsers, suggestions, executors, the Brigadier bridge | a thin layer of extra arguments, suspending executors and helpers |
| Package root | `dev.slne.surf.api.minestom.command` | `dev.jorel.commandapi` + `dev.slne.surf.api.paper.command` / `…velocity.command` |
| Registration | `CommandAPI.register` → a Brigadier dispatcher owned by surf | upstream CommandAPI's own registration |

The Minestom files carry the header *"Substantially translated from CommandAPI 12.0.0 … MIT
License, Copyright (c) 2020 - 2022 Jorel Ali"* — so the shape is familiar on purpose, but the types
are not the same types. `surf-api-core-api` does not export `commandapi-core`; it exports Brigadier
1.3.10 at compile scope, through `surf-api-command-api`.
`common/command/upstream/.../command/` (`SurfCommandUtil`, `WrapperCommandExceptionComponent`,
`CommandMessageFactory`, `SuspendArgumentHelper`) is built against **upstream** CommandAPI
(`compileOnlyApi(libs.commandapi.core)`). Only `surf-api-paper-api` and `surf-api-velocity-api`
export that module (`surf-api-command-upstream`), so Minestom code that names one of those types
does not compile. A module shared by a Paper and a Velocity plugin gets it with
`surfCoreApi { withSurfCommandUpstream() }`. `common/command/api` keeps `CommandRegistrar` and
`CommandExceptionBuilder`, which name no CommandAPI type and work on all three platforms. It also
holds the Brigadier command DSL that replaces CommandAPI: `command(name) { }` returns a command, and
a command class extends `SurfCommand` and overrides `CommandScope<S>.define()`. The command is
defined when it is first needed, at the latest at registration, so `define` can read the properties
of its class; a mistake throws `CommandDefinitionException` with the wrong path then. Paper,
Velocity, Minestom and microservices register and run such commands (below). Commands register
through `SurfCommandRegistry<S>`, a bean of each plugin context: surf-api registers the
`SurfCommand` beans of the plugin itself, and a hook injects the registry for commands that it
builds from data. A bean declares its sender type, in its class or as the return type of its
`@Bean` method. The registry takes commands until the enable phase ends and never removes one. Two
commands of one plugin with one label fail its start. `command/impl/.../registration/` holds the
registry and the bean scan.
The DSL's shared argument types are functions in `command.argument` (`word`, `integer`, `choice`,
`enum`, `list`, `duration` and the others), and `offlinePlayer` is in `surf-api-core-api`; they use
Brigadier's own types only. `offlinePlayer` takes a name or a dashed UUID. It asks the internal
`KnownPlayers` bean of the root context for the online players, the cached players and the
suggestions, and `PlayerLookupService` only for a name or UUID that bean does not know. `core-impl`
provides the `@Fallback` bean `LookupKnownPlayers`; Paper, Velocity and Minestom replace it with a
bean that adds their players. Only Paper hides players from a sender.
A built-in failure is a translatable component with a Minecraft key and no fallback, raised with
`failTranslated`. A Minecraft client shows its own translation of the key, and so does a Paper
server for its console. Where neither translates it, the platform renders it in English with
`CommandTranslations` of `surf-api-command-impl`. A new failure adds its key to `CommandFailureKey`
and its English text to `CommandTranslations`, after you checked the key and its placeholders in the
`en_us.json` of every supported Minecraft version. Those texts never go into `GlobalTranslator`:
Velocity renders each message to a player with it, so every player would read English.
The DSL's `fail` takes a `CommandFailureContext` as context parameter. `SurfCommandContext`,
`ArgumentContext` and `SuggestionContext` are one, so it compiles in executors, `map`, `parse`,
`filter` and suggestion providers only. A helper that fails declares
`context(_: CommandFailureContext)`; an extension of one of the three contexts must not, because two
contexts make `fail` ambiguous. Code without a context, such as a Brigadier `ArgumentType`, throws
`commandFailure(message)`.
A command of the DSL answers with `sendReply(component)` or `sendReply { success(…) }`, not with
`sender.sendMessage`, which reaches the sender under `/execute` and from a silent source too.
`sendReply(toSender = { }) { }` gives the sender a second text when the reply goes to another
player; that block runs only then. `CommandPlatform.reply` implements it: Paper sends to the
executor if it is a player, else to the source, and nothing for a silent source, through
`CommandSourceMessenger` (`paper/nms/api`, implemented in `paper/nms/shared-26`); Minestom sends to
the executor if it is a player, else to the sender; Velocity and microservices keep the default,
the sender. No platform uses `sendSuccess`, which a gamerule hides and which informs the other
operators.
A suggestion provider of the DSL runs in the scope of the command's owner and reads an earlier
argument with `target()`, unless that argument needs the executor. The read also resolves the
arguments before it. A sender has one pending request: a node of the DSL that is asked for
suggestions for another input of the sender cancels the providers of the previous one. A `fail` in a
provider, or in an argument that a read resolves, suggests nothing.
What every platform of the DSL has to do is the `CommandContract` in the test fixtures of
`surf-api-command-impl`. A change of shared behaviour adds or changes a case there; a platform runs
the cases with a `CommandContractHarness` of its own.

**The DSL on Paper** (`dev.slne.surf.api.paper.command`): `PaperCommand`, `PaperCommandScope`,
`PaperCommandContext` and `PaperCommandRegistry` are aliases for `CommandSender`;
`command(name) { }` there needs no type argument, and `node { }` adds a plain node of
`CommandSourceStack`.

```kotlin
@Component
class WarpCommand(private val warps: WarpService) : PaperCommand("warp") {
    override fun PaperCommandScope.define() {
        requires { warps.isOpen }
        val name = argument("name", word())

        executes { warps.teleport(playerOrThrow(), name()) }
    }
}

warps.open()
server.refreshCommands()
```

- The context has `sourceStack`, `executor`, `location`, `playerOrNull()`, `playerOrThrow()`,
  `entityOrNull()` and `entityOrThrow()`. `sender` is who issued the command; the others follow
  `/execute`.
- A command runs on the thread of its executor. Without one, an unmoved console runs on the global
  region and everything else on the region of its location.
- A failure of `fail` takes the server's `sendFailure`, so it reaches whoever issued the command,
  and a silent source or one that takes no failures gets none. Paper's `sendFailure` in the API
  does not color the message, and 26.1 and 26.2 have none. The console is the exception: unless
  the source is silent, it gets failures and replies through `sender.sendMessage`, because the
  server logs its own system messages there with a `System chat:` prefix.
- Paper gets the commands after all plugins are enabled and again after each datapack reload, so
  a registration after the plugin's enable phase throws. A label replaces a vanilla command; the
  vanilla one stays at `minecraft:<label>`. An alias that another plugin holds is logged.
- Providers, and `map` or `parse` of an earlier argument they read, run off the player's thread.
- `Player.refreshCommands()` and `Server.refreshCommands()` resend the tree after a requirement
  changed, once per tick and player. `requires` runs on Paper's command threads and also with a
  placeholder sender, where a predicate that throws counts as false. surf-api does not guard a
  requirement inside `node { }`, so that one must not throw.

**The DSL on Velocity** (`dev.slne.surf.api.velocity.command`): `VelocityCommand`,
`VelocityCommandScope`, `VelocityCommandContext` and `VelocityCommandRegistry` are aliases for
`CommandSource`; `command(name) { }` and `node { }` work as on Paper.

```kotlin
@Component
class HubCommand : VelocityCommand("hub") {
    override fun VelocityCommandScope.define() {
        argument("server", server()) { target ->
            executes { playerOrThrow().createConnectionRequest(target()).fireAndForget() }
        }

        literal("menu") {
            executesResult { FORWARD_TO_SERVER }
        }
    }
}
```

What differs from Paper:

- A proxy has no `/execute`: the context has `playerOrNull()` and `playerOrThrow()`, which read the
  `sender`, and no `executor`, `location` or `entity…`.
- `player()` (online, by name or UUID) and `server()` are the Velocity arguments; both can precede
  `executesResult`.
- `executesResult { FORWARD_TO_SERVER }` sends the line on to the backend server. `executes`
  cannot forward.
- An executor starts on the executor of its plugin and resumes on the dispatcher of the plugin's
  scope after a suspension. A command of a `node { }` runs on an executor of the proxy.
- Commands are offered once the enable of their plugin succeeded. Labels ignore case, so two surf
  plugins cannot hold `shop` and `Shop`; a label of another command of the proxy is replaced and
  logged.
- `Player.refreshCommands()` and `ProxyServer.refreshCommands()` send the list again, 50 ms later at
  the earliest and once for calls that arrive together. It keeps the commands of the backend
  server. `requires` runs on the proxy's network threads, so it must not block.
- A sender that is no player, such as the console, reads a built-in failure in English with the
  typed text, because the proxy has no Minecraft language files.

**The DSL on Minestom** (`dev.slne.surf.api.minestom.command`): `MinestomCommand`,
`MinestomCommandScope`, `MinestomCommandContext` and `MinestomCommandRegistry` are aliases for
Minestom's `CommandSender`; `command(name) { }` and `node { }` work as on Paper, and `node` adds a
node of `MinestomCommandSource`.

```kotlin
@Component
class WarpCommand(private val warps: WarpService) : MinestomCommand("warp") {
    override fun MinestomCommandScope.define() {
        val name = argument("name", word())

        executes { warps.teleport(playerOrThrow(), name()) }
    }
}

surfServer.commands.register(command("ping") { executes { sendReply(pong) } })

commandSource.copy(position = spawn).execute("warp hub")
```

What differs from Paper:

- There is no `sourceStack` and no `/execute`: the context has `commandSource`, `executor`,
  `position`, `instance`, `playerOrNull()`, `playerOrThrow()`, `entityOrNull()` and
  `entityOrThrow()`. A player runs a command as itself; the console has no executor.
- A plugin changes a source with `copy` and runs a line of the DSL with `source.execute(line)`. It
  throws Brigadier's `CommandSyntaxException` for a line that cannot be parsed.
- The console and every other sender that is no player read a built-in failure in English, with the
  typed text.
- A command starts on the thread that receives its line and resumes on the dispatcher of the
  plugin's scope.
- Server code that is no bean registers with `SurfMinestomServer.commands`, until the server is
  bound. A plugin's commands are offered once its enable succeeded.
- A label is unique across the DSL, the CommandAPI and Minestom's own commands, ignoring case. A
  failed enable keeps its labels taken, and its lines are reported as unknown commands.
- `ConnectionManager.refreshCommands()` sends every player the commands again. On a surf server
  `Player.refreshCommands()` sends on the player's next tick, once for calls that arrive together.
- The client is declared Brigadier's own argument types with their vanilla parsers; another type is
  declared as a greedy string. Redirects of a `node { }` are not declared.

**The DSL in a microservice** (`dev.slne.surf.microservice.api.command`): `MicroserviceCommand`,
`MicroserviceCommandScope`, `MicroserviceCommandContext` and `MicroserviceCommandRegistry` are
aliases for `MicroserviceCommandSender`; `command(name) { }` and `node { }` work as on Paper, and
`node` adds a node of `MicroserviceCommandSender`. The adapter is in
`infra/microservice/surf-microservice-runtime/.../runtime/command/`.

```kotlin
@Component
class BansCommand(private val bans: BanRepository) : MicroserviceCommand("bans", "b") {
    override fun MicroserviceCommandScope.define() {
        val player = argument("player", uuid())

        executes { sendReply { info("Active bans: ${bans.count(player())}") } }
    }
}
```

What differs from Paper:

- The sender is the console or `microservicectl`, told apart by `sender.source`. It has every
  permission. `sender.requestShutdown()` stops the service once the line has completed. There are no
  players, no `executor`, no `location` and no `/execute`, and no client tree to refresh.
- A failure makes `microservicectl` exit with `1`. The number of `executesResult` reaches nobody.
- A line completes once every command it started has completed; cancelling it cancels them.
- `microservicectl` hands over its arguments unchanged, each as one argument; a greedy argument
  takes the rest, joined by spaces. `commandLineOf` quotes what Brigadier would split for a
  `StringArgumentType` only. Another type gets the argument as it is, and the line fails where the
  type would not read it unchanged.
- Brigadier parses a console line, so only `string()` arguments take quotes.
- The console completes labels and arguments with `Tab`; there is no other client of suggestions.
- `CommandText` renders each message with `CommandTranslations` and then with Adventure's
  `GlobalTranslator`, to which a service adds its own translations.
- Labels ignore case. A command of the service replaces a built-in with one of its labels; two
  commands of the service with one label fail the start.
- Other standalone services get no commands: they have neither a console nor a socket for them.

Everything below is Minestom's CommandAPI port unless it says otherwise;
`references/paper-and-velocity.md` covers Paper and Velocity.

## `CommandAPICommand` or `CommandTree`

Both are builders that end in `register(namespace: String? = null)`, both implement
`CommandExecutable`, both carry aliases, permissions and requirements. The difference is the
argument shape:

- **`CommandAPICommand`** — one *linear* argument chain plus subcommands. `withArguments(vararg)`,
  `withOptionalArguments(vararg)` (marks each argument optional), `withSubcommand`/`withSubcommands`.
  Executors run after the last argument of the chain, or on the bare command when there are none.
  Pick it for `/cmd <a> <b>` and for `/cmd sub …` layouts.
- **`CommandTree`** — *branching* arguments. No `withArguments`; `then(argument)` starts a branch,
  and each branch carries its own nested arguments and executors. Permissions and requirements
  declared on the tree apply to every branch. Pick it when the same label takes genuinely different
  argument shapes.

Both flatten into the same internal form at `register()` time: `toDefinition()` → a
`CommandDefinition(name, aliases, paths)` of `CommandPath(arguments, executors, permissions,
requirements)`. That is where the validation lives, so these failures are
`CommandValidationException` from `register()`, not compile errors:

| Message | Cause |
| --- | --- |
| `Command name/alias '…' must contain only letters, digits, '.', '_' or '-'` | label pattern `[\p{L}\p{N}_.-]+` |
| `Command name and aliases must be unique` | duplicate after lowercasing |
| `Command '…' has no executable paths` | nothing declared an executor |
| `Required arguments cannot follow optional arguments` | per path |
| `Greedy arguments must be terminal` | greedy argument not last |
| `Executable path contains duplicate argument node names` | two non-literal arguments share a `nodeName` |
| `Executable path contains equal-specificity executor conflicts` | two executors of the same `ExecutorType` on one path |
| `Command '…' declares conflicting arguments named '…' at '…'` | sibling paths merge into one node with different `ArgumentKind`s |
| `Command '…' declares conflicting suggestions for the argument '…' at '…'` | sibling paths merge into one node whose arguments carry different suggestion providers; share one provider instance |
| `Command '…' declares more than one executable path ending at '…'` | two paths would execute at the same node |
| `Command '…' contains a subcommand cycle` / `Argument '…' contains a child cycle` | detected by identity, during flattening |

A namespace must match `[a-z0-9_.-]+`; with one, the name and every alias are also registered as
`namespace:label`.

## The Kotlin DSL

`command/dsl/CommandDsl.kt` — `commandAPICommand(name) { }` and `commandTree(name) { }`
**register immediately** (they end in `.register()`); the `(name, namespace) { }` overloads register
namespaced as well. Inside a command block, `subcommand(name) { }` builds a nested
`CommandAPICommand` and attaches it to the enclosing command. It returns `Unit`, so
`withSubcommand(subcommand(…))` does not compile; outside a command block, pass
`CommandAPICommand(name)` to `withSubcommand`.

Adapted from `local/minestom-example/src/main/kotlin/dev/slne/minestom/example/ExampleCommands.kt`:

```kotlin
commandAPICommand("example") {
    subcommand("highlight") {
        integerArgument("seconds", min = 1, max = 60, optional = true)
        playerExecutorSuspend { player, args ->
            val seconds = args.getOptional<Int>("seconds") ?: 5
            delay(seconds.seconds)
        }
    }
}

commandAPICommand("gamemode") {
    withAliases("gm")
    withPermission("example.gamemode")
    for (mode in GameMode.entries) {
        subcommand(mode.name.lowercase()) {
            playerExecutor { player, _ -> player.gameMode = mode }
        }
    }
}
```

`command/dsl/ArgumentDsl.kt` mirrors every argument type three times — as an extension on
`CommandAPICommand` (calls `withArguments`), on `CommandTree` (calls `then`) and on `Argument<T>`
(calls `then`, so it nests). The names are `<kind>Argument(nodeName, …, optional = false) { }`, and
the trailing block configures the created `Argument`. Nesting on an `Argument` is how a tree grows:

```kotlin
commandTree("warp") {
    stringArgument("name") {
        replaceSuggestionsAsync { warpNames() }
        booleanArgument("silent", optional = true) {
            playerExecutor { player, args ->
                val silent = args.getOptional<Boolean>("silent") ?: false
                teleport(player, args.get<String>("name"), silent)
            }
        }
    }
}
```

Because `silent` is optional, its executor also ends a path at `name`, so this one executor
answers `/warp spawn` and `/warp spawn true`. A second executor on `name` would end a second
executable path at the same node, and registration would fail with
`declares more than one executable path`.

## Arguments

`command/argument/Argument.kt` is the base class. An argument is a mutable builder: `setOptional`
(three overloads: a flag, a constant default, a `(CommandSender) -> T` default), `withPermission`,
`withRequirement`, the four suggestion functions, `executes`/`executesPlayer`/`executesConsole`
(via `CommandExecutable`) and `then(child)`.

The `Argument` constructor is internal, and so are its `kind`, `rawType`, `stringify`, `isGreedy`
and `listDelimiter` members: a consumer extends `CustomArgument` or `ListArgument`, never
`Argument`. The platform compiles an argument through its `@InternalSurfApi` snapshot,
`ArgumentDefinition<T>`, which names an `ArgumentKind<T>` and a `SuggestionMode<T>`; none of these
is API.

Groups, by file:

| File | Arguments |
| --- | --- |
| `PrimitiveArguments.kt` | `Boolean`, `Integer`, `Long`, `Float`, `Double` (each with `min`/`max`), `Enum`, `UUID`, `IntegerRange`, `FloatRange` |
| `StringArguments.kt` | `String` (word), `Text` (quotable), `GreedyString`, `Literal`, `MultiLiteral`, `Command` |
| `EntityArguments.kt` | `Player`, `Players`, `Entity`, `Entities` (each `allowEmpty` where plural), `EntityType` |
| `PositionArguments.kt` | `Position`, `Position2D`, `BlockPosition`, `Rotation`, `Angle`, `Axis` (+ the `Axis` enum and `Rotation` data class) |
| `RegistryArguments.kt` | `Sound`, `PotionEffect`, `Biome`, `Enchantment`, `Resource<T>`, `Instance` |
| `MinecraftArguments.kt` | `ResourceLocation`, `Time`, `TeamColor`, `Particle`, `GameMode` |
| `CompositeArguments.kt` | `CustomArgument<T, B>`, `ListArgument<T>`, plus `Argument<T>.map { }` and `Argument<T>.filter { }` |
| `SignedMessageArgument.kt` | `SignedMessage` — greedy, parsed by the platform, not by a Brigadier type |

`command/argument/parser/` holds the Brigadier `ArgumentType` implementations
(`UuidParser`, `TimeParser`, `AngleParser`, `IntegerRangeParser`, `FloatRangeParser`,
`FixedSetParser`, `RegistryParser`, `InstanceParser`, `ParticleParser`, `ResourceLocationParser`,
the coordinate parsers and the 720-line `EntitySelectorParser`). **Every one of them is
`internal`** — they are not API. Use the `Argument` subclass or its DSL function; write a new parser
only when you are adding a new argument type in the same package. Full catalogue, per-argument
behaviour and the `CustomArgument`/`ListArgument` rules: `references/minestom-arguments.md`.

## Reading arguments in an executor

`command/executor/CommandArguments.kt`. The platform builds it from `@InternalSurfApi`
`ParsedArgument(name, value, raw, isPresent)` entries. It offers:

```kotlin
val amount = args.get<Int>("amount")                 // throws when absent, null or the wrong type
val reason = args.getOptional<String>("reason")       // null when absent
val target: Player by args                            // delegate; property name is the node name
args.getRaw("amount"); args.getRaw(0); args[0]        // raw text, raw text by index, value by index
args.rawArguments()                                   // raw text of the present arguments, in order
"reason" in args                                      // declared and present
```

`get` with a non-null `T` throws `IllegalArgumentException` for an unknown name
(*"No argument named '…' exists"*), an absent required argument, a null value or a type mismatch.
Optional arguments with a default resolve to that default; optional arguments without one are
absent, so read them with `getOptional`.

## Executors

`CommandExecutable<SELF>` gives every command, tree and argument `executes`, `executesPlayer` and
`executesConsole`. `command/dsl/ExecutorDsl.kt` adds 18 more extensions, named from three
dimensions — sender (`any` / `player` / `console`), shape (`…Executor` taking `(sender, args)` or
`…ExecutionInfo` taking `ExecutionInfo<S>(sender, args, input)`) and mode (plain, `…Resulting…`
returning the Brigadier `Int`, or `…Suspend`): `anyExecutor`, `playerExecutionInfo`,
`consoleResultingExecutor`, `playerExecutorSuspend`,
`anyExecutionInfoSuspend`, and so on. There is no suspending *resulting* executor.

The suspending variants take `scope: () -> CoroutineScope` (the default is surf-api's server-wide
async scope, which no plugin owns and nothing cancels) or a `CoroutineScope` directly; pass the
plugin's injected `CoroutineScope` to end the work with the plugin. They are launched by
`launchCommandExecutor`, which reports a `CommandFailureException` to the sender as its component
and anything else as a logged generic German failure. Only one executor per `ExecutorType` per
path; the bridge prefers the sender-specific one and falls back to `ANY`. Full matrix:
`references/minestom-executors.md`.

## Permissions and requirements

`withPermission(permission: String)` and `withRequirement((CommandSender) -> Boolean)` exist on
`CommandAPICommand`, `CommandTree` and `Argument<T>`. Both accumulate — every permission and every
requirement must pass — and both are inherited down a path by `flatten()`. A blank permission throws
(`CommandValidationException` on a command, `IllegalArgumentException` on an argument).

Resolution goes through the internal `MinestomPermissions`
(`minestom/permission/MinestomPermissions.kt`), which `CommandSender.hasPermission` calls:
`ConsoleSender` and `ServerSender` always resolve to `TriState.TRUE`, a `Player` goes to the
installed `PermissionProvider`, anything else is `NOT_SET` — so with **no provider installed players
hold no permissions at all**, and a non-player, non-console sender passes only while no permission
is declared. Permissions and requirements are also applied when the command tree is declared to a
client, so a sender who fails them does not see the node (`DeclareCommandsMerger`).
A subcommand's own permissions and requirements are copied onto the literal that selects it, which
is what hides the literal rather than only refusing it.

**Entity selectors need `surf.command.selector`.** On Minestom, `PlayerArgument`, `PlayersArgument`,
`EntityArgument` and `EntitiesArgument` accept an `@` selector (`@a`, `@e`, `@p`, `@r`, `@n`, `@s`)
only from a `Player` holding that permission; any other `Player` gets `Selector not allowed` at the
`@`, before the selector is parsed or resolved, and is not offered selectors as suggestions. Names
and UUIDs need no permission. The console, the server sender and any other non-player sender are not
checked. Grant the permission to staff groups only: `@a` and `@e[distance=..]` let a sender probe
and address players other than itself. A selector option Minestom cannot back, `tag=` included,
fails to parse as unsupported.

## Registering a command

A plugin's commands are beans. In the plugin's enable phase, before its `onEnable` hooks run,
surf-api registers:

- every bean that **is** a command: a class extending `CommandAPICommand` or `CommandTree` (on
  Paper and Velocity CommandAPI's, on Minestom surf's own), whose `register()` surf-api calls;
- every `CommandRegistrar` bean (`common/command/api/.../command/CommandRegistrar.kt`), whose
  `register()` surf-api calls once. It fits the DSL, which registers while it builds:

```kotlin
@Component
class WarpCommands(private val warps: WarpService) : CommandRegistrar {
    override fun register() {
        commandTree("warp") {
            stringArgument("name") {
                playerExecutorSuspend { player, args -> warps.teleport(player, args.get<String>("name")) }
            }
        }
    }
}
```

Keep DSL calls inside `register()`. Called from a constructor, a property initializer or a `@Bean`
method, the DSL registers the command while the context is still being built, before the enable
phase.

Only beans of the plugin's own contexts count. Paper and Velocity register them through
`CommandApiCommandBeans` in `surf-api-core-impl` and never unregister them, because plugins are not
reloaded. Minestom registers them through the plugin manager's `PluginRegistrations` and removes
them with the plugin's other commands when the plugin is disabled. Commands of the DSL are never
removed.

| Platform | Underneath |
| --- | --- |
| Minestom | `commandAPICommand("x") { … }` / `commandTree("x") { … }`, or `CommandAPICommand("x").…register(namespace)`. `CommandAPI.unregister(name)` removes a label with its aliases and namespaced forms. The platform must be installed (it is, after server startup) or every call throws `IllegalStateException`. A command registered while a `SurfMinestomPlugin` lifecycle function runs, or from within its `scope`, is tracked by `PluginCommands` against that plugin and unregistered when it is disabled. A label already used by a native Minestom command is rejected, not shadowed. |
| Paper | upstream CommandAPI through `dev.jorel.commandapi.kotlindsl.commandAPICommand` / `commandTree`; the `commandapi-paper-plugin` artifact is `compileOnlyApi` and provides the runtime. The `dev.slne.surf.api.gradle.paper-plugin` Gradle plugin declares `CommandAPI` as a required server dependency with join-classpath, loaded before the plugin, because Paper does not pass CommandAPI's classes on through surf-api; a `CommandAPI` entry of the build script's own wins |
| Velocity | upstream CommandAPI through `commandapi-velocity-core` + `commandapi-kotlin-velocity` |

`CommandAPI.execute(sender, input)` runs an input (no leading slash) and returns the Brigadier
result; `CommandAPI.failWithString(message)` / `failWithMessage(component)` abort the running
command with a `CommandFailureException` that carries a component.

## The Brigadier bridge (Minestom)

`platform/minestom/impl/src/main/kotlin/dev/slne/surf/api/minestom/server/impl/command/brigadier/`.
What it does for you, so that you rarely need to open it:

- builds a real `com.mojang.brigadier.CommandDispatcher` from the flattened `CommandPath`s, so
  parsing, dispatch and `@`-selectors behave like vanilla;
- registers the commands **in that dispatcher, not in Minestom's `CommandManager`** — the manager
  reaches them through `CommandAPIHook`, which `CommandManagerMixin` calls, and falls back to
  Minestom's own handling when no surf platform is active;
- picks the executor matching the sender type at dispatch time and reports
  *"Dieser Befehl kann von diesem Absendertyp nicht ausgeführt werden."* when none fits;
- merges the commands into the `DeclareCommandsPacket` per player, omitting what the player may not
  use, and derives each node's vanilla parser and properties (`NodeDeclaration`) so the client
  validates and suggests like vanilla;
- answers tab completion from the dispatcher (`MinestomSuggestionListener`), running suggestion
  providers in a coroutine so they may suspend;
- renders syntax failures in vanilla's layout — heading, the input with the failing remainder
  underlined, a `command.context.here` marker (`CommandDispatchFailures`);
- supplies the signed message for a `SignedMessageArgument` from the packet, or an unsigned one.

Read `references/minestom-brigadier-bridge.md` before touching it; its internals are only relevant
when you change how arguments are *declared* to the client.

## Not in this skill

Read the sibling skill instead of inferring its rules from here: `surf-api-dialogs` for dialogs,
`surf-api-messages` for `Component` building and `Colors`, `surf-api-inventory` for menus,
`surf-api-components` for beans and the plugin context, `surf-api-events` for the event bus, `surf-api-nms` for
the Paper NMS bridges, `surf-api-paper` and `surf-api-minestom` for the plugin/server scaffolding a
command is registered from, and `surf-api-build` for the Gradle side. Paper's
`AdventureCompoundBinaryTagArgument` and `AsyncSignedMessageArgument` go through NMS bridges whose
mechanics belong to `surf-api-nms`.

## References

Read on demand, not up front:

- `references/minestom-arguments.md` — every argument type with its value type, defaults and
  failure messages; `ArgumentKind`; `CustomArgument`, `ListArgument`, `map`, `filter`.
- `references/minestom-executors.md` — the full executor matrix, `ExecutionInfo`,
  `ExecutorDefinition`, the suspending path and failure reporting.
- `references/suggestions.md` — `ArgumentSuggestions`, `SafeSuggestions`, `SuggestionsBranch`,
  `StringTooltip`/`Tooltip`, `SuggestionFilter`, the four suggestion modes and which arguments
  reject them.
- `references/paper-and-velocity.md` — what surf adds on top of upstream CommandAPI: extra
  arguments, suspending executors, `CommandArguments` await helpers, the shared `common/command`
  modules: `surf-api-command-upstream` for the exception types and `awaiting` helpers,
  `surf-api-command-api` for what every platform shares.
- `references/minestom-brigadier-bridge.md` — file-by-file walk of the bridge, for when you change
  argument declaration or dispatch.
