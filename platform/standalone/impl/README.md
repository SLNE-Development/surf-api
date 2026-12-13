# surf-api-standalone-impl

The runtime for plain JVM services without a Minecraft server.

- `SurfApiStandaloneBootstrap`, which creates surf-api's root context, and `adopt` for a Spring
  Boot context
- `StandaloneApplication`, the application that the root context hosts
- the internal standalone implementations of the core API

The aggregate `surf-api-standalone` re-exports the whole module. See the `surf-api-standalone`
skill.
