# surf-api-npc-api

The shared types of the NPC API, without any Paper or Minestom type.

- `SurfNpcs`, the NPCs of one plugin, and `Npc` with `GlobalNpc` and `ViewerNpc`
- the settings and builder DSL, equipment, skins and typed property keys
- `NpcLocation`, which names its world by key
- `NpcInteractEvent`

Declarations only, with no runtime wiring. `surf-api-npc-impl` implements them.
No platform provides a `SurfNpcs` bean yet.
