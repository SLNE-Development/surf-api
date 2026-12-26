# surf-redis

`surf-redis` is a Redis-based coordination and synchronization library designed for distributed
JVM applications.

It provides:
- a central Redis API abstraction
- replicated in-memory data structures (value, list, set, map)
- simple Redis-backed caches

The library is built on top of **Redisson**, **Reactor**, and **Kotlin coroutines**.

Events and request/response messaging moved to [surf-nats](../nats/README.md#migrating-from-surf-redis-and-surf-rabbitmq).

---

## Configuration

Connection settings come from `redis/config.yml` in the data folder of surf-api. Environment variables
override them. `config.yml` accepts the four keys listed in the table below, spelled in kebab-case
(`client-name`, not `clientName`); a key in any other spelling is ignored.

A `config.yml` of the retired `surf-redis-paper`, `surf-redis-velocity` and `surf-redis-minestom` plugins (also as
`surf-api-redis-paper`, `surf-api-redis-velocity` and `surf-api-redis-minestom`) is copied there once, on the first
start without `redis/config.yml`.

### Environment variables

Each variable overrides the matching `config.yml` key. Precedence is
**environment variable → `config.yml` → built-in default**.

| Variable                 | Type                  | `config.yml` key | Default                             |
|--------------------------|-----------------------|------------------|-------------------------------------|
| `SURF_REDIS_HOST`        | string                | `host`           | `localhost`                         |
| `SURF_REDIS_PORT`        | int, `0`–`65535`      | `port`           | `6379`                              |
| `SURF_REDIS_PASSWORD`    | string (secret)       | `password`       | none (no authentication)            |
| `SURF_REDIS_CLIENT_NAME` | string                | `client-name`    | `surf-redis-client-<random UUID>`   |

```bash
export SURF_REDIS_HOST=redis.internal
export SURF_REDIS_PORT=6380
export SURF_REDIS_PASSWORD='super-secret'
export SURF_REDIS_CLIENT_NAME=lobby-01
```

`SURF_REDIS_CLIENT_NAME` is used as-is as the Redis client name (`CLIENT SETNAME`). All plugins in the
process that connect with the same host, port and credentials share one Redisson connection pool, so
the name identifies the server process rather than an individual plugin.

### Resolution behavior

**Set-but-empty is not the same as unset.** A variable only falls back to `config.yml` when it is
*missing* from the environment. A variable that is present but empty wins the override with an empty
value — `SURF_REDIS_HOST=""` produces an empty host, not `localhost`, and an empty
`SURF_REDIS_CLIENT_NAME` produces an empty client name. `SURF_REDIS_PASSWORD` is the
only exception: an empty password is treated as no authentication. To fall back to `config.yml`,
**unset the variable** instead of blanking it.

**Values are read once.** Only the process environment (`System.getenv`) is consulted — no `.env`
file and no JVM system properties. `config.yml` and the environment are snapshotted together on
first access, so changing the environment afterwards has no effect.

**Invalid values fail on first use.** A non-numeric or out-of-range `SURF_REDIS_PORT` throws when the
configuration is first accessed — during connection setup, not at plugin load. The error names the
offending variable; the raw value of `SURF_REDIS_PASSWORD` is redacted from failure messages.

---

## Concepts

### RedisApi

`RedisApi` is the central entry point.  
It creates the Redis-backed components and holds a share of the underlying Redisson client. It is
the consumer view and has no lifecycle members: `OwnedRedisApi`, the type `RedisApi.create`
returns, adds `freeze()`, `connect()`, `freezeAndConnect()`, `disconnect()` and `close()`. Calling
them in the wrong order throws `IllegalStateException`.

In a surf-api plugin, the plugin context provides the `RedisApi` and manages its lifecycle (see
[Usage in a surf-api plugin](#usage-in-a-surf-api-plugin-recommended)). That instance is no
`OwnedRedisApi`, so a bean cannot inject one.

`RedisApi.redisson` and `RedisApi.redissonReactive` return guarded views of the shared client. A
call fails with `IllegalStateException` while the instance is not connected, and `shutdown` is
refused.

### Connection sharing

Every `RedisApi` in the same process whose connection settings are equivalent — same host, port,
TLS/Unix-socket transport and credentials — shares **one** physical Redisson client and connection
pool. Ten plugins on one server therefore use a single pool instead of ten. Connections that differ in
any of these settings stay isolated.

Only the connection is shared. Each `RedisApi` keeps its own sync structures and caches. Connecting
or disconnecting one instance does not affect another:

* the first instance to connect creates the shared client, later ones join it
* `disconnect()` releases the instance's share; the client is shut down once the last instance using
  it has disconnected
* a connection failure leaves nothing behind, and an instance whose components fail to initialize
  releases its share again
* clients that are still held when surf-api shuts down are shut down and their
  owners logged as a warning

Redis runs only inside a surf-api runtime, which owns the process-wide networking through the
internal `RedisInstance`. surf-api provides Redis on Paper, Velocity and Minestom, and to a
standalone application that opts in, see [below](#usage-in-a-standalone-application). There is no
`surf-redis-standalone` module. `RedisApi.create` reads surf-api's root context, so it works only
once that context exists: not in a Paper plugin's bootstrapper.

---

## Usage in a surf-api plugin (recommended)

surf-api bundles surf-redis into its plugin on Paper, Velocity and Minestom. To compile against it,
call `withSurfRedis()` in the extension of the surf-api Gradle plugin, for example
`surfPaperPluginApi { withSurfRedis() }`. It adds
`dev.slne.surf.api:surf-api-redis-api:<plugin version>` to `compileOnly`, at the version of the
Gradle plugin like the surf-api platform dependency. Your plugin jar neither bundles nor relocates
surf-redis.

`surf-api-redis-api` is published as a shaded jar. Redisson and Netty are relocated, so import them from the
relocated packages:

```kotlin
import dev.slne.surf.redis.libs.redisson.api.RedissonClient
import dev.slne.surf.redis.libs.redisson.api.RedissonReactiveClient
import dev.slne.surf.redis.shaded.io.netty.buffer.ByteBuf
```

The two relocation prefixes, `dev.slne.surf.redis.libs.` for Redisson and the other bundled
libraries and `dev.slne.surf.redis.shaded.` for Netty, are frozen: both appear in the signatures of
the public API, so changing one breaks every plugin compiled against it. The ABI dump
`surf-redis-api/api/surf-api-redis-api.api` records the relocated names, because its dump task
applies the relocation map of the shaded jar. `checkKotlinAbi` therefore fails when a prefix
changes.

Every plugin context holds a managed `RedisApi`; a bean injects it and creates its sync structures and
caches while the context refreshes, in a constructor, a property initializer or a `@Bean` method.

```kotlin
@Service
class OnlineService(redis: RedisApi) {
    private val online = redis.createSyncSet<UUID>("online-players")
}
```

surf-api freezes and connects the instance right after the context refreshed, before `onLoad`, and
disconnects it when the context closes. A plugin never calls `freeze()`, `connect()` or
`disconnect()` on it, and creating a structure after the freeze throws `IllegalStateException`.
`RedissonClient` and `RedissonReactiveClient` are injectable too; their calls fail with
`IllegalStateException` while Redis is not connected. A plugin that injects none of them never starts
the Redis networking.

---

## Usage in a standalone application

A standalone application that is not a microservice, such as surf-discord, opts into Redis in its
build script:

```kotlin
surfStandaloneApi {
    withSurfRedis()
}
```

The switch adds `dev.slne.surf.api:surf-api-redis-spring` to `api`. surf-api's root context, which
hosts the application, then holds a managed `RedisApi` that a bean injects exactly as in a plugin.
The application passes the folder of its configuration as `StandaloneApplication.dataDirectory`;
Redis reads `redis/config.yml` there, and the start fails without a data directory.

Without the switch no Redis integration is on the class path. The microservice runtime never
contains it, and a build check pins that.

---

## Sync Structures

Sync structures maintain local in-memory state and synchronize it via Redis.
They are **eventually consistent**.

All sync structures:

* are created via `RedisApi`
* expose a local view
* propagate mutations asynchronously
* provide listener support

### SyncValue

Replicated single value.

```kotlin
val onlineCount =
    redisApi.createSyncValue(
        "example:online-count",
        defaultValue = 0
    )

onlineCount.set(onlineCount.get() + 1)
```

Property delegate support:

```kotlin
var count by onlineCount.asProperty()
count++
```

### SyncList

Replicated ordered list.

```kotlin
val players =
    redisApi.createSyncList<String>(
        "example:players"
    )

players += "Alice"
players.remove("Bob")
```

### SyncSet

Replicated set.

```kotlin
val onlinePlayers =
    redisApi.createSyncSet<String>(
        "example:online-players"
    )

onlinePlayers += "Alice"
onlinePlayers -= "Bob"
```

### SyncMap

Replicated key-value map.

```kotlin
val playerScores =
    redisApi.createSyncMap<UUID, Int>(
        "example:scores"
    )

playerScores[playerId] = 42
```

### Custom codecs for synchronized structures

Every synchronized structure has an overload accepting a `RedisCodec`; maps accept independent key
and value codecs. The codec is used for snapshots, Redis storage, stream changes, local replication,
resynchronization, defaults, and reloads. Values go directly through the codec into a delimiter-safe
binary representation and are never converted through JSON.

```kotlin
import dev.slne.surf.redis.codec.RedisCodec
import dev.slne.surf.redis.codec.readString
import dev.slne.surf.redis.codec.readUuid
import dev.slne.surf.redis.codec.readVarInt
import dev.slne.surf.redis.codec.writeString
import dev.slne.surf.redis.codec.writeUuid
import dev.slne.surf.redis.codec.writeVarInt
import dev.slne.surf.redis.shaded.io.netty.buffer.ByteBuf
import java.util.UUID

data class PlayerState(val name: String, val score: Int)

object PlayerStateCodec : RedisCodec<PlayerState> {
    override val codecId = "example:player-state" // optional
    override val version = 1 // optional

    override fun encode(buffer: ByteBuf, value: PlayerState) {
        buffer.writeString(value.name, maxLength = 64)
        buffer.writeVarInt(value.score)
    }

    override fun decode(buffer: ByteBuf) = PlayerState(
        name = buffer.readString(maxLength = 64),
        score = buffer.readVarInt()
    )
}

object UUIDBinaryCodec : RedisCodec<UUID> {
    override val codecId = "example:uuid-128"
    override fun encode(buffer: ByteBuf, value: UUID) = buffer.writeUuid(value)
    override fun decode(buffer: ByteBuf): UUID = buffer.readUuid()
}

val states = redisApi.createSyncMap(
    id = "example:player-states",
    keyCodec = UUIDBinaryCodec,
    valueCodec = PlayerStateCodec
)

val queue = redisApi.createSyncList(
    id = "example:player-queue",
    codec = UUIDBinaryCodec
)
```

The same `codec = ...` overload is available for `SyncSet` and `SyncValue` (with
`defaultValue = ...`). Create all structures before `freeze()`.

`codecId` and `version` identify a structure's wire format. Clients using the same structure ID must
use matching identities. Surf Redis stores short-lived codec metadata beside custom-coded structures
and fails connection on a detected mismatch. It also refuses to attach a custom codec to existing
data with no codec metadata, because that data may use the JSON representation.

Codec failures identify both codec and structure context. Payload and collection sizes have safety
limits to prevent uncontrolled allocation from malformed data. Codec instances may be invoked
concurrently and must be thread-safe. They read and write a caller-owned `ByteBuf` and must never
retain, release, or store it.

> [!IMPORTANT]
> Switching an existing synchronized structure from JSON to a custom codec is a data migration, not
> an in-place configuration change. Use a new structure ID or deliberately remove/migrate the old
> Redis keys while every client is stopped.

### Unreadable values

A stored value that the serializer or codec cannot decode, for example one written by another
version of its class, does not fail the structure. The first load and every resync log a warning
with the Redis key and leave the value out of the local view:

* A `SyncMap` leaves out the entry, a `SyncSet` or `SyncList` the element. A `SyncList` index counts
  the readable elements only, except in `getRemote`, `setRemote` and `removeAtRemote`, which take
  the Redis index.
* A `SyncValue` reads as its default value, also through `getRemote`. Its unreadable value matches
  no expected value of `compareAndSetRemote`, not even the default value; `set`, `setAndAwait` and
  `getAndSetRemote` replace it.

The value stays in Redis until a write replaces or removes it. `clear` sends nothing while the local
view is empty, whereas `clearRemote` removes unreadable values as well. Except for
`SyncValue.getRemote`, a `*Remote` method that returns one stored value, such as `SyncMap.getRemote`
or `removeRemote`, throws when it cannot decode it, after its write was committed if it wrote.
`putIfAbsentRemote`, `computeRemote`, `updateAndGetRemote` and `getAndUpdateRemote` throw without
writing. An event of another node that carries an unreadable value makes the node resync, which
reads the whole structure.

---

## Listeners

All sync structures support listeners. `addListener` returns an `AutoCloseable`; closing it
unregisters the listener:

```kotlin
val registration = playerScores.addListener { change ->
    when (change) {
        is SyncMapChange.Put -> println("Score updated: ${change.key}")
        is SyncMapChange.Removed -> println("Score removed: ${change.key}")
        SyncMapChange.Cleared -> println("Scores cleared")
    }
}

registration.close()
```

The change types are generic and covariant: a `SyncSet<UUID>` delivers `SyncSetChange<UUID>`, so
`SyncSetChange.Added.element` is a `UUID`. `Cleared` is a `data object` of the list, map and set
change types. Every append to a `SyncList` is a `SyncListChange.Added(index, element)`, on the node
that appended and on every other node.

The thread that invokes a listener depends on where the change was made:

| Change | Listener runs |
|--------|---------------|
| A mutation on this node, such as `put` or `addAndAwait` | Synchronously on the calling thread, after the local view changed and before the write to Redis is issued |
| A `*Remote` mutation on this node | On the thread that resumes the calling coroutine after Redis committed the write |
| A change made by another node | On a Redisson thread |
| A change that a resync finds | On a Redisson thread |

Events of a mutation on this node and events that another thread delivers at the same time, those of
a resync included, have no guaranteed order relative to each other. A listener that needs the
current state reads the structure.

A listener must not block. Hand the event over to the owning thread or dispatcher before touching
state that belongs to one, such as a Paper server's main thread. A listener that throws is logged
and does not affect the caller or the other listeners.

A structure resyncs when its local view may differ from Redis, as described under
[Guarantees & Non-Guarantees](#guarantees--non-guarantees). It then replaces the view with a fresh
snapshot and delivers the difference to its listeners in the change types above:

* The events describe how the view changed, not which mutations Redis ran. A change that was undone
  between the two states, or that left the encoding of a value the same, yields no event.
* A resync never emits `Cleared`; it reports each removed element or entry.
* A `SyncList` reports `Updated`, `RemovedAt` and `Added`. Each index refers to the list as the
  earlier events of the same resync left it, so `Added` need not be at the end.

The first load of a structure, while its `RedisApi` connects, notifies nobody.

---

## When a node sees a change

Every sync structure and cache reads its Redis stream in a loop of its own. A write wakes the loops
of the other nodes over the Pub/Sub channel `surf-redis:sync:wakeup`, and they read at once. A sync
structure publishes the wakeup when Redis has answered the write; a cache publishes it from the
script that writes. A node does not wake itself. A full batch of 200 events is followed by the next
read at once.

Without a wakeup a loop reads every 15 seconds. The first of these reads comes at a random point
within them, so that the loops of one node spread out.

**A lost wakeup delays a change by up to 15 seconds.** A wakeup is not stored, so a node misses it
while its connection is down, and the writer sends none when its write timed out or the publication
failed. The change arrives with the next fallback read, or earlier with the wakeup of a later write
to the same structure or cache. Until then the view of a sync structure and the near cache of a
cache show the old state.

A Redis user needs access to the channel `surf-redis:sync:wakeup`, also for a `RedisApi` that has
caches only. A `RedisApi` whose user cannot subscribe to it fails to connect.

---

## Caches

### SimpleRedisCache

Key-value cache with TTL.

```kotlin
val cache =
    redisApi.createSimpleRedisCache<String, Player>(
        namespace = "players",
        ttl = 30.seconds,
        negativeTtl = 3.seconds,
    )

cache.put("alice", player)
val cached = cache.getCached("alice")
```

`negativeTtl` is how long a `null` result of `cachedOrLoadNullable` is remembered, on every node.
Pass `null` to remember none, so that the loader runs on every call for an absent key.

### SimpleSetRedisCache

Set-based cache with optional indexes.

```kotlin
val cache =
    redisApi.createSimpleSetRedisCache<Player>(
        namespace = "players",
        ttl = 30.seconds,
        negativeTtl = 3.seconds,
        idOf = { it.id.toString() },
    )

cache.put(player)
```

`negativeTtl` is how long a `null` result of `findCachedByIndexOrLoadNullable` is remembered for its
index value on the node that ran the loader. Storing an element with that index value ends it
early. A lookup by condition has no key to remember a `null` under and always runs its loader.

Both factories use the namespace verbatim: `players:eu` and `players_eu` are different caches. An
index name must not contain `:`.

A cached value that the serializer cannot decode is a miss. The cache logs a warning with its key
and does not refresh its TTL, so the key expires unless a write, such as the one after the loader of
`cachedOrLoad`, replaces it.

---

## Internal APIs

Some APIs are annotated with `@InternalRedisAPI`.

These APIs:

* are **not stable**
* may change or be removed without notice
* must not be used by consumers

---

## Concurrency tests

The connection-sharing registry is checked with JetBrains Lincheck model checking. These tests run
as part of `check`; they can also be run directly:

```bash
./gradlew :surf-api-redis:surf-api-redis-core:lincheckTest
```

---

## Guarantees & Non-Guarantees

Guaranteed:

* Local operations are non-blocking
* Once writes stop, the nodes converge on what Redis holds, apart from the loss or rollback of keys
  described below

A node applies its own optimistic write to the local view before Redis commits it. When Redis
acknowledges the write, the node resyncs if the acknowledged version does not directly follow the
version the local view held when the write began, if at that moment an event of another node was
being applied or a `*Remote` write of the node had not finished applying its event, including its
listeners, or if a snapshot replaced the local view in between. Own writes issued back to back, each
before Redis acknowledged the previous one, resync the structure.

The node also resyncs when a write changed the local view but Redis answers it as a no-op, when
`removeIf` or `removeIfAndAwait` fails before it sends its write, and when either of them keeps an
element of a list in front of a removed one that has the same encoding. A `SyncMap` value type
should implement `equals` by content: without it, a put of a new instance with the same content
resyncs the map.

A `*Remote` write changes the local view only after Redis committed it. The node resyncs if an
event that Redis committed later reached the local view first, if an event of another node is being
applied at the same time, or if the write throws after its script was sent.

Cancelling the caller of a write does not cancel the write. An `*AndAwait` write still reconciles
its acknowledgement. A `*Remote` write returns, or throws its cancellation, only after Redisson
received the answer or gave up on it, and its event reaches the local view once the dispatcher of
the caller resumes the write. If that dispatcher rejects the resumption, a resync replaces the
local view. Do not block that dispatcher.

A write of a cache changes the near cache when Redis answers. A caller that is already cancelled
sends no write. A sent write that fails, or whose caller is cancelled, drops the near cache entries
that it affects, so that the cache does not serve a value that Redis may have replaced. Redis may
answer a write even after its caller was cancelled. That answer drops the entries again and stores
no value. A `SimpleSetRedisCache` clears its whole near cache instead of single entries.

A node can process the event of another node's write while its own read or write of that key is
still unanswered. It does not cache that answer, which may be older than the other write.

A remote read never replaces the local view. When `SyncValue.getRemote` or `snapshotRemote` reads a
state that is ahead of it, the node resyncs, so `get` or `snapshot` right after the call may still
return the older state.

A resync, like the first load of a structure, applies its snapshot only once no own write of the
node is in flight and no event of another node is half applied. While it waits, the node applies no
events of other nodes, so a node that writes continuously postpones its resync and the connect of
its `RedisApi`. A load that has waited about five seconds logs a warning.

A node also resyncs on a change that no answer accounts for:

* Its poll reads an event of its own that no answer reported and that no write in flight can still
  report, such as the commit of a write that timed out or of a script that Redisson sent twice.
  Without a wakeup of another node, that read can come up to 15 seconds after the commit.
* A `SyncValue` set of another node replaced another value than the node holds. The listeners hear
  about it from the resync, not from the event.
* The version counter of a structure started again because Redis lost its keys. The node notices it
  at the first event of the new counter, provided the stream held an entry when the node connected,
  the node has polled one since, or the node holds a version and another node made the event.

Redisson sends a script again when its answer is later than the response timeout, although Redis may
already have run it. The nodes converge on what Redis then holds, which may contain the write twice:
a list `add` or `addRemote` appends two elements, a list `remove`, `removeIf`, `removeRemote` or
`removeAt` may remove two equal elements, `removeAtRemote` may also remove the element that moved to
the index and then returns only that one, and `updateAndGetRemote`, `getAndUpdateRemote` and
`computeRemote` may apply their function twice.

The call may then report what the second run of the script found. A conditional `*Remote` write may
report that it changed nothing, `setRemote`, `putRemote` and `getAndSetRemote` may return the new
value as the previous one, and `setAndAwait` or `removeAtAndAwait` of a list may throw
`ConcurrentModificationException` although Redis applied the write. A write that Redisson gave up on
may still commit later, although its `*AndAwait` or `*Remote` call failed.

A node stays behind when Redis loses the keys of a structure and no write follows, unless a keyspace
notification reports the loss.

A node can also stay behind when Redis returns to an older state without losing the keys, for
example after a failover to a replica that lagged or a restart from an older dump. The node skips
the events of other nodes up to the version it holds and applies the later ones on top of its newer
view, so its view differs from Redis until it resyncs. A failed stream read makes it resync, as does
a write of its own that gets a version below the one it holds. An idle structure reads only every
15 seconds, so an outage between two reads triggers no resync.

Not guaranteed:

* Strong consistency
* Total ordering across nodes
* Delivery in the presence of network partitions
* Exactly-once semantics

---

## Common Pitfalls

### 1. Creating sync structures after `freeze()`

All sync structures (`SyncValue`, `SyncList`, `SyncSet`, `SyncMap`) and caches **must be created
before** `OwnedRedisApi.freeze()` is called. Creating one afterwards throws an exception.

In a surf-api plugin, surf-api freezes the plugin's `RedisApi` right after the context refreshed.
Create structures in a constructor, a property initializer or a `@Bean` method of a singleton bean,
which all run during the refresh. A bean created later, for example a lazy bean or one obtained
through an `ObjectProvider` after the start, cannot create structures.

When you call `freezeAndConnect()` yourself, note that structures are often created in services that depend on
Redis rather than in the code that owns the `RedisApi`, so initialize every such service first:

```kotlin
class RedisSetup {

    val redisApi = RedisApi.create("my-app")

    fun connect() {
        // Initialize every service that creates sync structures first.
        SomeService.init(redisApi)
        AnotherService.init(redisApi)

        redisApi.freezeAndConnect()
    }
}
```

> [!TIP]
> If a service creates sync structures, it must be initialized before `OwnedRedisApi.freeze()`.

---

### 2. Treating sync structures as strongly consistent

Sync structures are **eventually consistent**.

Do **not** assume:

* immediate visibility on other nodes
* global ordering guarantees
* exactly-once delivery

They are designed for coordination and shared state, not transactional consistency.

---

### 3. Assuming sync structures survive full cluster shutdown

Sync structures rely on Redis keys with TTL.

If **all nodes go offline**, the remote state may expire.
The next node will start from the default/snapshot behavior defined by the structure.

Design your application logic accordingly.
