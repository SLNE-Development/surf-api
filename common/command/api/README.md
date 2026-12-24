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
  then. No platform registers or runs such a command yet.

`fail` compiles only where a `CommandFailureContext` is in reach: in an executor, in the functions of
an argument type and in a suggestion provider. A function of yours that fails declares the context:

```kotlin
context(_: CommandFailureContext)
fun requireOpen(shop: Shop) {
    if (!shop.isOpen) fail { error("The shop is closed.") }
}
```

An extension of `SurfCommandContext`, `ArgumentContext` or `SuggestionContext` must not declare it:
its receiver is the context already, and a second one makes `fail` ambiguous. Code without a
context, such as a Brigadier `ArgumentType`, throws `commandFailure(message)`.

The module has no runtime half; each platform runtime registers the commands. It compiles against Brigadier
1.3.10 and exports it at compile scope; whoever runs the code ships Brigadier. The helpers bound to
upstream CommandAPI (`SurfCommandUtil` and others) live in `surf-api-command-upstream`, which only
Paper and Velocity see. See the `surf-api-commands` skill.
