# surf-api-redis-spring

The Spring integration. `RedisContextContributor` gives every plugin context a lazy `RedisApi` and the Redisson clients.
Bundled into each platform's surf-api plugin. A standalone application carries it only after
`withSurfRedis()` in `surfStandaloneApi { }`; the microservice runtime never contains it.

See [surf-redis](../README.md) for the library.
