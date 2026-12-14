# surf-api-command-api

The command types that name no CommandAPI type, so every platform sees them.

- `CommandRegistrar`
- `CommandExceptionBuilder`

It has no runtime half; each platform runtime registers the commands. The helpers bound to upstream
CommandAPI (`SurfCommandUtil` and others) live in `surf-api-command-upstream`, which only Paper and
Velocity see. See the `surf-api-commands` skill.
