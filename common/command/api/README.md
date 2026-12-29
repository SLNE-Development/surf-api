# surf-api-command-api

The command types that name no CommandAPI type, so every platform sees them.

- `CommandRegistrar`
- `CommandExceptionBuilder`
- The Brigadier command DSL: `command`, `SurfCommand` and `CommandScope` define a command;
  `CommandArgumentType`, `nativeArgument` and the `CommandArgument` handle describe its arguments;
  `SurfCommandContext`, `ArgumentContext`, `SuggestionContext`, `CommandFailureContext`, `fail` and
  `commandFailure` serve its executors, parsers and suggestions. A command class extends
  `SurfCommand` and overrides `CommandScope<S>.define()`, which runs when the command is first
  needed, not in the constructor. A mistake in a definition throws `CommandDefinitionException`
  then. Paper and Velocity register and run such a command; Minestom does not yet.
- `SurfCommandRegistry<S>`, typed by the sender of a platform: a command for another platform's
  sender does not compile against it, a `SurfCommand<Audience>` compiles against every one. Code
  for every platform injects `SurfCommandRegistry<Audience>`. It takes commands until the enable
  phase of its plugin ends, and no command can be removed; switch a command with `requires { }`. A
  command bean needs no call of its own.
- The arguments that every platform shares, in the package `command.argument`: `word`, `string`,
  `greedyString`, `boolean`, `integer`, `long`, `float`, `double`, `choice`, `enum`, `list`,
  `duration`, `uuid`, `integerRange`, `doubleRange` and `miniMessage`. `offlinePlayer` is in
  `surf-api-core-api`, because it needs `PlayerLookupService`. Their failures are translatable
  components with Minecraft's own keys, so a Minecraft client shows them in its language, and
  surf-api renders them in English for a console that cannot translate them; the numbers and
  `boolean` fail with Brigadier's own messages.

`fail` compiles only where a `CommandFailureContext` is in reach: in an executor, in the functions
of an argument type and in a suggestion provider. A function of yours that fails declares the
context:

```kotlin
context(_: CommandFailureContext)
fun requireOpen(shop: Shop) {
    if (!shop.isOpen) fail { error("The shop is closed.") }
}
```

An extension of `SurfCommandContext`, `ArgumentContext` or `SuggestionContext` must not declare it:
its receiver is the context already, and a second one makes `fail` ambiguous. Code without a
context, such as a Brigadier `ArgumentType`, throws `commandFailure(message)`.

`surf-api-command-impl` holds the registry of each owner, builds the Brigadier nodes of a command,
answers their suggestion requests and runs it. The Paper and Velocity runtimes bundle it.
`surf-api-command-api` compiles against Brigadier 1.3.10 and exports it at compile scope; whoever
runs the code ships Brigadier. The helpers bound to upstream CommandAPI (`SurfCommandUtil` and
others) live in `surf-api-command-upstream`, which only Paper and Velocity see. See the
`surf-api-commands` skill.
