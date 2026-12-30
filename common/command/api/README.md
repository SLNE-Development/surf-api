# surf-api-command-api

The command types that name no CommandAPI type, so every platform sees them.

- `CommandRegistrar`
- `CommandExceptionBuilder`
- The Brigadier command DSL: `command`, `SurfCommand` and `CommandScope` define a command;
  `CommandArgumentType`, `nativeArgument` and the `CommandArgument` handle describe its arguments;
  `SurfCommandContext`, `ArgumentContext`, `SuggestionContext`, `CommandFailureContext`,
  `sendReply`, `fail` and `commandFailure` serve its executors, parsers and suggestions. A command
  class extends `SurfCommand` and overrides `CommandScope<S>.define()`, which runs when the command
  is first needed, not in the constructor. A mistake in a definition throws
  `CommandDefinitionException` then. Paper, Velocity, Minestom and the microservice runtime
  register and run such a command.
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

`sendReply` answers a command as Minecraft's own commands do. The recipient is the executor if it
is a player, else the sender; on Paper a silent source, such as a function, gets nothing. No
gamerule hides the reply, and nobody else gets a copy. A second text can reach the sender when the
reply goes to another player, as with `/execute as`:

```kotlin
executes {
    val player = playerOrThrow()
    warps.create(player, name())

    sendReply(
        toSender = { success("${player.name}'s warp was created.") },
    ) {
        success("Your warp was created.")
    }
}
```

On Velocity and in a service the sender is the recipient, so `toSender` never runs. On Paper a
failure follows the rules of the server's own failures: it reaches whoever issued the command, and
a silent source or one that takes no failures gets none. The console gets failures and replies as
plain messages, without the `System chat:` prefix that the server logs before its own.

`surf-api-command-impl` holds the registry of each owner, builds the Brigadier nodes of a command,
answers their suggestion requests and runs it. The Paper, Velocity and Minestom runtimes bundle it,
and the microservice runtime depends on it.
`surf-api-command-api` compiles against Brigadier 1.3.10 and exports it at compile scope; whoever
runs the code ships Brigadier. The helpers bound to upstream CommandAPI (`SurfCommandUtil` and
others) live in `surf-api-command-upstream`, which only Paper and Velocity see. See the
`surf-api-commands` skill.
