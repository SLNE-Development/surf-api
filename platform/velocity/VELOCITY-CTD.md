# What surf-api needs Velocity-CTD for

surf-api requires Velocity-CTD. On another Velocity build it logs one error and shuts the proxy
down before the proxy opens its port. It recognizes Velocity-CTD by the virtual plugin
`velocityctd`, which Velocity-CTD registers before it loads the plugins; the original Velocity
registers `velocity` instead.

This file lists what surf-api uses of Velocity-CTD, and so what a move to another fork has to
replace.

## Velocity-CTD members

Every use of a member that only Velocity-CTD has goes through the internal object `VelocityCtd` in
`surf-api-velocity-impl`. Each member of the object has an entry of the same name below, and
`VelocityCtdListTest` fails when the two differ.

### `sendAvailableCommands`

- **What surf-api does with it:** sends a player the command list again, so that a change of the
  proxy's commands reaches the client without a server switch. No surf-api feature calls it yet.
- **Velocity-CTD:** `ConnectedPlayer.sendAvailableCommands()` of
  `com.velocitypowered.proxy.connection.client`. Velocity-CTD keeps the command list of the backend
  server in `VelocityServerConnection.backendCommandsNode` and merges it with the commands of the
  proxy.
- **Since:** surf-api 4.0.0
- **Original Velocity:** no such method. It forgets the command list of the backend server after
  sending it, so a client sees a change only after the next server switch.
- **Another fork:** keep the command list that each backend server sends, per server connection, and
  add a method that merges it with the commands of the proxy, fires `PlayerAvailableCommandsEvent`
  and writes the packet to the player again.

## Velocity internals that both builds have

The original Velocity has these too, so they are not part of `VelocityCtd`. A change of the fork can
break them as well. All are in `com.velocitypowered.proxy.event`.

| Internal | What surf-api does with it | surf-api class |
|---|---|---|
| `VelocityEventManager` | requires it as the event manager | `SuspendingEventHandler` |
| `VelocityEventManager.handlerAdapters` | adds its own adapter | `VelocityEventManagerProxy` |
| `CustomHandlerAdapter` | creates one, for `suspend` handlers | `CustomHandlerAdapterProxy` |
