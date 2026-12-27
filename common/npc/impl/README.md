# surf-api-npc-impl

The platform-independent implementation of the NPC API.

- `OwnedNpcs`, the NPCs of one plugin, with unique names
- the state of an NPC, its changes and the drafts of builder and update blocks
- `NpcBodies`, which keeps the body of every NPC of a server in line with its state: one flush per
  NPC at a time, an index by chunk and a repair every second
- `NpcPlatform` and `NpcBody`, which each platform implements
