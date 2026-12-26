# surf-api-core-api

The platform-independent contracts of surf-api and the module most code compiles against.

- `SurfApiCore` and `PlayerLookupService`
- `offlinePlayer`, the argument of the command DSL for a player who may be offline. It takes a name
  or a dashed UUID and returns the UUID. It suggests the online players that the sender may see and
  up to 100 cached names. A name or UUID that neither the server nor a cache knows is looked up
  with `PlayerLookupService`. A standalone application knows only the players that the service has
  cached.
- PacketEvents extensions
- re-exports of the common domains (`common`, `messages`, `event`, `nbt`, `reflection`, `command`,
  `luckperms`, `serialization`), the registry keys and the Spring contracts

Downstream projects depend on the aggregate `surf-api-core` instead of this module.
