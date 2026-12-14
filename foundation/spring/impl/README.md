# surf-api-spring-impl

The context machinery shared by every platform runtime.

- `SurfRootContext`, `PluginContext` and `SurfContextManager`: building, refreshing and closing the
  root and plugin contexts
- `ContextContributor`, the extension point of surf-api modules, and the code that runs
  `ContextPhaseListener` beans
- plugin exports and imports, component scanning, lifecycle hook ordering, and the coroutine and
  class loader elements of a plugin

Every public declaration is `@InternalSurfApi`, and the module has no ABI dump. What an application
implements or catches, such as `ContextPhaseListener` and `PluginContextException`, lives in
`surf-api-spring-api`.

See `docs/spring-migration.md` for how the contexts are wired.
