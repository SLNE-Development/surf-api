# Patches for r2dbc-pool

`surf-api-database-r2dbc` bundles r2dbc-pool as built from `vendor/r2dbc-pool`: upstream tag
`v1.0.3.RELEASE` (submodule `vendor/r2dbc-pool-Upstream`) plus the patches here. Patch 0001 adds the
Gradle build; every other patch fixes a bug, carries its tests and names the upstream report in its
commit message. r2dbc-pool is licensed under the Apache License 2.0; a source file that a patch
changes says so in its header.

Generate the build from the repository root, then run its tests:

```bash
git submodule update --init --recursive
cd vendor && ./gradlew applyPatches && cd ..
./gradlew :r2dbc-pool:test
```

To change a patch, commit in `vendor/r2dbc-pool` and run `./gradlew makePatches` in `vendor/`. Add a
patch only for a ported fix or a proven bug, with a test, and keep the upstream formatting. The
dependency versions come from `gradle/libs.versions.toml`.

## Known limits

- Patch 0003: a `flatMap` mapper on `create()` that throws synchronously, or a `timeout()` directly on
  `create()` that fires during the delivery, keeps the slot acquired. `usingWhen` and
  `maxAcquireTime` avoid both. Exposed, the only consumer in surf-api, acquires in a non-cancellable
  context and meets neither.
- The auto-commit mode is not restored on release. The next borrower of a connection left in
  manual-commit mode has to commit, or the release rolls its work back.
- A release waits for its rollback without a time bound.
- Read in the sources, not reproduced: in reactor-pool 1.2.10 a failed `warmup()` loses permits, and a
  shutdown can leave an idle connection open; in r2dbc-mariadb 1.4.2 a connect that
  `maxCreateConnectionTime` cancels may leave its socket open; a connection kept after `close()` still
  passes `rollbackTransaction()` to the driver.

## Upstream reports

The issues and pull requests that were open upstream on 2026-12-22.

| Report | Decision |
|---|---|
| 211, 221, 239, 240; pull requests 228, 235, 237 | fixed or ported by the patches |
| 208 | fixed by patch 0003: `toFuture()` keeps the connection it received |
| 206, 212, 219 | not reproduced; the leak and open-transaction paths they point to are fixed |
| 232 | part 1 fixed; part 2 is no bug, the slot is free before the connection closes |
| 233, pull request 236 | fixed except for restoring the auto-commit mode, which Exposed does not need |
| 234, pull request 238 | declined: `maxReleaseTime` is a new option, and Exposed's own rollback has no bound either |
| 216, pull request 230 | declined: changes only a log level |
| 138, 151, 164, pull request 225 | declined in the pool: a retry would exceed `maxAcquireTime`, and `PooledConnections` already evicts a connection that its driver reports as closed. A silently dropped one still fails the transaction that gets it |
| 213 | no pool bug: the application waits for a second connection while it holds one |
| pull request 210 | superseded by 237 |
| pull requests 203, 214 | not needed: the versions come from the surf-api catalog |
| 5, 6, 162, 187, 195, 207, pull request 205 | declined: features |
| 226 | declined: upstream documentation |
