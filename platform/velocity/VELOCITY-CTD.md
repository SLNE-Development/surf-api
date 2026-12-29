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

- **What surf-api does with it:** sends a player the command list again, so that a changed
  requirement of a proxy command reaches the client without a server switch.
  `Player.refreshCommands()` and `ProxyServer.refreshCommands()` end in it.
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

The original Velocity has these too, so they need no entry above. A change of the fork can break
them as well. All are below `com.velocitypowered.proxy`.

| Internal | What surf-api does with it | surf-api class |
|---|---|---|
| `event.VelocityEventManager` | requires it as the event manager | `SuspendingEventHandler` |
| `event.VelocityEventManager.handlerAdapters` | adds its own adapter | `VelocityEventManagerProxy` |
| `event.CustomHandlerAdapter` | creates one, for `suspend` handlers | `CustomHandlerAdapterProxy` |
| `command.brigadier.VelocityBrigadierCommandWrapper` | wraps each executor of a command of the DSL, so that it runs on the executor of its plugin | `VelocityCommandPlatform` |
| `connection.client.ConnectedPlayer.getConnection().eventLoop()` | builds a command list on the thread of the player's connection | `VelocityCtd` |
