# surf-api-paper-scenario-test

Scenario tests with real player connections against a real Paper server. Bots built on
MCProtocolLib join the offline-mode server and act like players. The probe plugin of
`local/paper-scenario-probe` reports what the server sees. The plugin of
`local/paper-scenario-owner` owns temporary inventory sessions that must outlive their owner.
The server comes from
`local/paper-server-harness`, which the Paper shared-bean boot test also uses.

Local only, because it downloads and boots a real server. Missing inputs, a checksum mismatch or a
machine without Docker make the tests skip, so check that the output says `PASSED`.

## Running it

```shell
./gradlew :surf-api-paper-scenario-test:paperScenarioTest
```

Gradle properties:

- `-Psurf.bootTest.jvmArgs="<args>"`: whitespace-separated JVM arguments for the test JVM and the
  server, for example `-Djavax.net.ssl.trustStoreType=Windows-ROOT` behind a TLS-intercepting
  proxy
- `-Psurf.paperServerTest.serverJar=<path>`: runs this server jar, such as a locally built
  SurfCanvas jar, instead of the pinned Paper jar. The test prints which jar each run starts

The server directory is `build/paper-server-test/server`. Each test class starts on a fresh world;
the console output of every run is in `harness-console.log` there.

## What a scenario has

- `ScenarioServer`: the running server, its brokers and its bots. `connect(name)` joins a bot and
  waits for the server's join event. `stop()`, `kill()` and `start()` stop the server normally,
  kill the process without saving, and start it again on the same world.
- `Bot`: one player connection. It selects a hotbar slot, right-clicks a block to open a chest or
  crafting table, left-clicks a slot of the open container or its own inventory (which picks an
  item up onto the cursor), closes the container, attacks or interacts with an entity, uses its
  held item, waits for its death, respawns and disconnects. It also records what only the client
  sees: the lore of the items in its inventory menu, the entities spawned and removed for it and
  the NPCs it would show.
- `Probe`: sends requests to the probe plugin and waits for its replies and events. `inventory`
  reports the hotbar slot, the cursor, the open view and every slot; `items` reports the dropped
  items around a position. `awaitInventory` polls until a report matches, because bot actions
  reach the server asynchronously. Further requests set blocks, read and store block data, cause
  explosions, teleport players, register packet lore handlers and show visualizers.

Assert on what the probe reports, never on what a bot believes. A bot's recordings prove only
which packets the server sent, which is what packet-level features such as packet lore and the
visualizer change.

## NPC scenarios

- `NpcContractScenarioTest` runs the NPC contract of `common/npc/impl` inside the server, one
  dynamic test per case. The case asks the test over a loopback socket (`NpcContractBridge`) to
  join, move and click with bots and to report what their clients show.
- `NpcClientScenarioTest` checks the packets a client gets: none for a non-viewer, one rotation
  update per movement and only for the mover, and one body after a death, a world change and a body
  that another plugin moved.
- `NpcRegionScenarioTest` puts NPCs and viewers in two regions. Only SurfCanvas has regions; on
  Paper it checks the behaviour alone.

A bot's `clientWorld` holds what a vanilla client would show of NPCs, starting every value that a
spawn leaves out at the default of the client. Bots cannot see how a client draws an NPC: the
height of a name tag, smooth turning and how far a body follows its head need a vanilla client.

## Adding a scenario

1. Write a test class in `src/paperTest/kotlin` like `BotHarnessScenarioTest`: start a
   `ScenarioServer` in `@BeforeAll` with `TestInstance.Lifecycle.PER_CLASS` and close it in
   `@AfterAll`. Booting takes most of a minute, so group scenarios that can share a server.
2. Give every test bots with names of its own (3 to 16 letters, digits or underscores), so tests do
   not depend on their order.
3. When the scenario needs the server to do something the probe cannot yet do, add a bean to the
   probe plugin that implements `ProbeAction`, and a method on `Probe` that calls it. The action
   runs on the server thread; switch to the owner of a player, block or entity through
   `PaperDispatchers`, so the action also works on SurfCanvas.
4. When it needs a player action that `Bot` lacks, send the packet from a new `Bot` method and
   track in `Bot.PacketHandler` only what later packets or the scenario's assertions need.
