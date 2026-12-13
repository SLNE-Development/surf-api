# surf-api-minestom-npc-impl

The NPC feature of a surf Minestom server: mannequin NPCs, including their mixins.

A server project switches it on with `withNpcLib()` in `surfMinestomServer { }`.

`MannequinNpc` and `mannequinNpc { }` live in `surf-api-minestom-api`. This module holds the
StomNPCs-backed implementation behind `MannequinNpcFactory`, so no StomNPCs type appears in the API.
