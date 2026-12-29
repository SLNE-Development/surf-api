# surf-api-velocity-impl

The surf-api plugin for Velocity: the runtime that hosts surf-api's root context and every plugin's
contexts.

- the plugin lifecycle and the Spring wiring
- registration of the commands of the Brigadier DSL and the refresh of a player's command list
- config support and reflective access to Velocity internals
- the shadow jar that bundles Spring and the NATS and Redis integrations

surf-api requires Velocity-CTD. On another Velocity build it shuts the proxy down before the proxy
opens its port. [VELOCITY-CTD.md](../VELOCITY-CTD.md) lists what surf-api uses of Velocity-CTD.
