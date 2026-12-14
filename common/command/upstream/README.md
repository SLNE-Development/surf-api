# surf-api-command-upstream

The command helpers bound to upstream CommandAPI and Brigadier, for Paper and Velocity.

- `SurfCommandUtil`
- `WrapperCommandExceptionComponent`, a Brigadier exception that carries a component
- `CommandMessageFactory`, which each platform runtime implements
- the suspending argument helpers `awaiting` and `awaitingOrNull`

`surf-api-paper-api` and `surf-api-velocity-api` export this module. Minestom and standalone have no
upstream CommandAPI and do not export it, so a reference to one of these types fails to compile
there. `CommandRegistrar` and `CommandExceptionBuilder` stay in `surf-api-command-api`, which every
platform sees.

Packages are unchanged: the types still live in `dev.slne.surf.api.command`. It has no runtime half.
See the `surf-api-commands` skill.
