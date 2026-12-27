# surf-api-bom

A Gradle platform that aligns every published surf-api module, the infra modules included, to one
version. It also constrains `kotlinx-serialization-protobuf` strictly to the version that the
surf-api runtime ships.

Modules built only outside CI are left out; see `notPublished` in `build.gradle.kts`.
