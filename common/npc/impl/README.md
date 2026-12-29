# surf-api-npc-impl

The platform-independent implementation of the NPC API.

- `OwnedNpcs`, the NPCs of one plugin, with unique names
- the state of an NPC, its changes and the drafts of builder and update blocks
- `NpcBodies`, which keeps the body of every NPC of a server in line with its state: one flush per
  NPC at a time, an index by chunk and a repair every second
- `NpcInteractions`, which turns a click into an `NpcInteractEvent`, and `NpcClickGuard`, which
  catches the interaction that the client sends after a click
- `ViewerRotations`, which decides what rotation each viewer of an NPC gets
- `NpcContextContributor`, which gives every plugin context its own `SurfNpcs`
- `NpcPlatform` and `NpcBody`, which each platform implements

## Contract suite

The test fixtures hold `NpcContract`, the behaviour that every platform shows, as named cases
without a test framework. A platform implements `NpcContractHarness`, runs each case with
`NpcContract.run` and may skip a case only with a reason, which the result carries.
`FakePlatformContractTest` runs the cases against a server in memory, and
`NpcContractScenarioTest` of `local/paper-scenario-test` runs them on a real Paper or SurfCanvas
server. The fixtures are not published; a platform module depends on them with
`testImplementation(testFixtures(projects.surfApiNpcImpl))`.
