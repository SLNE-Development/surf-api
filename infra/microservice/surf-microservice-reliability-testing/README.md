# surf-api-microservice-reliability-testing

`TransactionalHandlerFixture`, which runs code as a transactional handler against a test database
and records the events it would publish. The surf Gradle plugin adds the module to
`testImplementation` together with `surf-api-microservice-reliability`, unless the platform
extension sets `testing { enabled = false }`.

See [surf-microservice](../README.md#modules) for the library.
