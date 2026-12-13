# External callers

This guide is for applications that do not run surf-nats on the JVM but exchange messages with applications that
do, for example a web panel written in TypeScript. There are two ways to connect:

- On Node.js, use the client `@slne/surf-api-nats` with [protobuf-es](https://github.com/bufbuild/protobuf-es) schemas
  (see [TypeScript client](#typescript-client)). It implements everything in this guide.
- With any other NATS client, follow the [wire format](#wire-format) and encode the messages with a Protocol
  Buffers library.

Read the [README](../README.md) first for the concepts: clients, contracts, events, services, and persistent
methods.

## Before you start

- **Get the contracts.** Every contract module publishes its `.proto` files to the weaver registry. On Node.js,
  the weaver CLI fetches them into one directory (see [Fetching the contracts](#fetching-the-contracts)). With any
  other client, download the artifact from weaver (see its REST API). The contracts import
  `surf/nats/v1/options.proto` and the `surf/types/v1` messages from the artifact
  `dev.slne.surf.api:surf-api-nats-types-common`, and Paper contracts the `surf/types/paper/v1` messages from
  `dev.slne.surf.api:surf-api-nats-types-paper`. A published contract module lists
  these artifacts as dependencies, so one fetch brings them along. The `google/protobuf` files come with your
  Protocol Buffers tooling.
- **The contract is the address.** Subjects and streams derive from the proto full names of the event message, the
  service, and the `rpc`, for example `surf.roles.v1.RolesService`. Any application can publish and receive any event
  and call any service without a client name. Renaming a message, a service, or an `rpc`, or moving it to another
  package, changes its address.
- **Register persistent services first.** Registration on the JVM creates the JetStream stream of a persistent
  service. External callers never create it, and their persistent calls fail until the service has been registered
  once.

How you call a method depends on whether it is persistent, which instances it addresses, and what it returns (see
[What a call does](../README.md#what-a-call-does)). The contract shows all three: look for `persistent` and
`recipients` in the `(surf.nats.v1.service)` and `(surf.nats.v1.method)` options, and for a response of type
`google.protobuf.Empty`.

The examples in this guide use the event `NameChanged` from the README and this service:

```proto
// surf/roles/v1/roles_service.proto
syntax = "proto2";

package surf.roles.v1;

option java_package = "dev.slne.surf.roles.proto.v1";

import "google/protobuf/empty.proto";
import "surf/nats/v1/options.proto";

service RolesService {
  rpc Lookup(LookupRequest) returns (LookupResponse);
  rpc Whitelist(WhitelistRequest) returns (google.protobuf.Empty) {
    option (surf.nats.v1.method) = { persistent: true };
  }
}

message LookupRequest {
  required int64 user_id = 1;
}

message LookupResponse {
  optional string role = 1;
}

message WhitelistRequest {
  optional WhitelistAction action = 1;
  required int64 user_id = 2;
}

enum WhitelistAction {
  WHITELIST_ACTION_UNSPECIFIED = 0;
  WHITELIST_ACTION_ADD = 1;
  WHITELIST_ACTION_REMOVE = 2;
}
```

## TypeScript client

The surf-nats build publishes the npm package `@slne/surf-api-nats` to the npm repository `npm-releases-public` of
weaver. Projects read it through the anonymous group `npm-public`. Point the `@slne` scope at that group in the
`.npmrc` of your project:

```ini
@slne:registry=https://weaver.slne.dev/npm/npm-public/
```

Then install the package and its peer dependency:

```sh
npm install @slne/surf-api-nats "@bufbuild/protobuf@^2.16.0"
```

A release has the version of the surf-api release and the dist-tag `latest`. A snapshot build has the version
`<version>.<yyyyMMddHHmmss>` with a UTC timestamp, for example `4.1.0-SNAPSHOT.20261112093000`, and the dist-tag
`snapshot`, so `npm install @slne/surf-api-nats@snapshot` installs the newest snapshot. To build the package locally,
run the following command in the root of the surf-api repository:

```sh
./gradlew :surf-api-nats:surf-api-nats-core:jsNodeProductionLibraryDistribution
```

The task writes the package to `infra/nats/surf-nats-core/build/dist/js/productionLibrary`. Its
`package.json` pins the exact versions of the build. The manifest that is published to the registry
comes from `assembleJsPackage` and is written to `infra/nats/surf-nats-core/build/packages/js`.

The published package runs on Node.js and exports ES modules with TypeScript declarations. It
depends on `@nats-io/transport-node`, `@nats-io/jetstream`, and `@nats-io/obj` `^3.4.0`, and needs
`@bufbuild/protobuf` `^2.16.0` as a peer dependency. The package installs no build tools. The client
does not load `@bufbuild/protoplugin`; only the `protoc-gen-surf-nats` binary does. The package
declares it as an optional peer dependency `^2.16.0`, which npm does not install. To run the binary,
add it to the project:

```sh
npm install --save-dev "@bufbuild/protoplugin@^2.16.0"
```

### Fetching the contracts

The weaver CLI `@slne/weaver-cli` needs Node 22 or newer. Add it as a development dependency:

```sh
npm install --save-dev @slne/weaver-cli
```

Describe what to fetch in `weaver.json` next to `package.json`:

```json
{
  "url": "https://weaver.slne.dev",
  "repositories": ["proto-releases-public"],
  "dependencies": ["dev.slne.surf.profiles:profiles-contracts:1.4.0"],
  "outDir": "./proto"
}
```

`dependencies` lists the contract artifacts as `group:name:version`, with exact versions. The CLI also fetches their
dependencies, including the surf-nats protos. `repositories` is the lookup order. `WEAVER_URL` overrides `url`.
Private repositories need an API key with read access in `WEAVER_TOKEN`. The public repository needs none.

```sh
npx weaver fetch
```

The CLI replaces `outDir` on every fetch, so add it to `.gitignore`. Run `weaver fetch` in a script, for example
as `postinstall`, so that everyone has the same files. Then generate the schemas from that directory.

### Schemas and clients

Generate the schemas from the contracts with [buf](https://buf.build/) and `@bufbuild/protoc-gen-es` 2.16.0, and a
typed client per service with `protoc-gen-surf-nats`, which the package `@slne/surf-api-nats` ships as a binary. With the
contracts in `proto/`, the `outDir` of `weaver.json`:

```yaml
# buf.yaml
version: v2
modules:
  - path: proto
```

```yaml
# buf.gen.yaml
version: v2
plugins:
  - local: protoc-gen-es
    out: src/gen
    opt:
      - target=js+dts
      - import_extension=js
  - local: protoc-gen-surf-nats
    out: src/gen
    opt:
      - target=js+dts
      - import_extension=js
```

```sh
npx buf generate
```

Generate `surf/nats/v1/options.proto` together with the contracts: the client reads the surf-nats options, such as
`event`, `persistent`, and `recipients`, from the generated schemas. protoc-gen-es drops the enum prefix as Kotlin
does, so `WHITELIST_ACTION_ADD` is `WhitelistAction.ADD` in both.

For every `.proto` file that declares a service, `protoc-gen-surf-nats` writes `<file>_nats.js` and `<file>_nats.d.ts`
(or `<file>_nats.ts` with `target=ts`). These files import the `<file>_pb` files of protoc-gen-es, so both plugins
need the same `out` directory. `protoc-gen-surf-nats` is built on `@bufbuild/protoplugin` and takes the same standard
options as protoc-gen-es, for example:

| Option             | Values                                 | Default  |
|--------------------|----------------------------------------|----------|
| `target`           | `js`, `ts`, `dts`, joined with `+`     | `js+dts` |
| `import_extension` | `none`, `js`, `ts`                     | `none`   |

If `protoc-gen-surf-nats` is not on the `PATH`, run the script of the package:
`local: ["node", "node_modules/@slne/surf-api-nats/bin/protoc-gen-surf-nats.mjs"]`. The plugin applies the contract rules
of the Gradle plugin and fails on contracts that the JVM side rejects, such as a package without a `.v<N>` suffix or
a streaming `rpc`.

### Connecting

```ts
import { connect } from "@slne/surf-api-nats";

const nats = await connect({ name: "panel", servers: "nats://localhost:4222", token: "change-me" });

// On shutdown:
await nats.close();
```

`name` is your own client name, in lowercase letters and digits separated by hyphens. It identifies your
application in the `Surf-Origin` header and names the connection. `servers` takes an array or a comma-separated
string and defaults to `nats://localhost:4222`. Set at most one way to authenticate: `token`, `user` with `pass`, or
`credsFile`. Empty strings count as unset. The client does not read environment variables. Pass their values
yourself. `connect` rejects when no server answers within `connectTimeoutMs`, 5000 by default. Once connected, the
client reconnects indefinitely after a connection loss. `nats.origin` holds the `Surf-Origin` value of the client,
`<name>@<instance id>`.

The client addresses events and services by the proto full names of their schemas and needs no other setting to
reach them.

### Events

```ts
import { NameChangedSchema } from "./gen/surf/profiles/v1/name_changed_pb.js";

nats.publish(NameChangedSchema, { playerId: "alice", name: "Alice" });

const registration = await nats.listen(NameChangedSchema, (event, context) => {
    console.log(`${event.playerId} is now ${event.name}, published by ${context.origin}`);
});

// To stop listening:
registration.close();
```

`publish` checks the message before it sends it: every `required` field must be set, also in nested messages.
`publish` returns `void` and does not wait for the server, like `NatsClient.publish` on the JVM: the connection buffers
the event, and `close()` sends the buffered events before it ends. An invalid message, an invalid `eventId`, an event
above the NATS max payload and a closed client throw synchronously. Delivery is not guaranteed: instances that are
offline miss the event.

Every publish sends a new random event id (`Surf-Event-Id`). To repeat one event, for example after a failure of your
own, pass the same `eventId` (1 to 128 visible ASCII characters) in the publish options:

```ts
nats.publish(NameChangedSchema, { playerId: "alice", name: "Alice" }, { eventId: "name-alice-42" });
```

Listeners that deduplicate by event id, such as Kotlin listeners with `NatsEventDeduplicator`, act once on such a
repeat. The `context` of a handler carries `origin`, `isFromThisClient`, and the `eventId` of the publisher, which is
`null` when the publisher sent none.

`listen` delivers every event to this connection by default (`recipients: "ALL_INSTANCES"`). With
`recipients: "ANY_INSTANCE"`, each event goes to one listener among the connections with your client name.
`ignoreFromThisClient: true` skips the events this client published. It works only with `ALL_INSTANCES`. A handler
may return a promise. If it throws or the promise rejects, the client logs the error. Events that cannot be decoded,
or that lack a required field, are dropped with a warning.

### Calls

```ts
import { isFieldSet } from "@bufbuild/protobuf";
import { createRolesServiceClient } from "./gen/surf/roles/v1/roles_service_nats.js";
import { LookupResponseSchema, WhitelistAction } from "./gen/surf/roles/v1/roles_service_pb.js";

const roles = createRolesServiceClient(nats);

const response = await roles.lookup({ userId: 42n });
if (isFieldSet(response, LookupResponseSchema.field.role)) {
    console.log(`user 42 has role ${response.role}`);
}

await roles.whitelist({ action: WhitelistAction.ADD, userId: 42n }, { timeoutMs: 10_000 });
```

`createRolesServiceClient` returns a `RolesServiceClient`, an interface with one method per `rpc`, which tests can
replace with a fake. Each method takes an init object of the request message and optional `CallOptions`. It returns
the response message, or nothing for a response of type `google.protobuf.Empty`. An `ALL_INSTANCES` method with a
response message returns an `Answer` instead: `{ known: true, value }` for the first known answer, or
`{ known: false }` when every running instance answered unknown or none serves the method. If no
instance knows an answer and some threw, it throws the first error an instance replied with. If
`timeoutMs` passes before every running instance has answered, it throws a `NatsCallTimeoutError`.

Like a Kotlin caller, the TS client learns the running instances from the presence messages (see
[Subjects](#subjects)). It subscribes to the presence subject of a service and publishes a `query`
on the first call to that service, and again after a reconnect. For about one second after each
query a call ends only at its first known answer or at `timeoutMs`, so the first call to a service
that often answers unknown takes the full `timeoutMs`. At `timeoutMs` the call resolves with
`{ known: false }` only if that second has passed, at least one instance is known and every known
instance has answered. Otherwise it throws, so without a known answer a `timeoutMs` below one
second on the first call to a service always throws. A client with restricted NATS permissions
needs the right to subscribe to and publish on `surf.presence.>`.

The generated methods delegate to `nats.call` and `nats.callAnswer`, which also take the method descriptors of
protoc-gen-es directly, for example `nats.call(RolesService.method.lookup, { userId: 42n })`. `call` handles every
kind of method except `ALL_INSTANCES` methods with a response message, which need `callAnswer`.
`timeoutMs` overrides the timeout of the contract (default 5 seconds, persistent 60 seconds). Like `publish`, `call`
checks the request before it sends it. An `optional` field without a `[default]` and of a non-enum type is `null`
in Kotlin when unset. Check it with `isFieldSet`. Kotlin omits fields whose value equals their default or the enum's
zero value, so presence carries no meaning for those.

A persistent call without a result returns once JetStream has stored the call. The client sends it again with the
same `Nats-Msg-Id` until JetStream confirms it or the timeout expires. The timeout can be at most two minutes. The
client creates the object store buckets for [large payloads](#large-payloads) when they are missing, but never a
stream.

To repeat a persistent call safely after a timeout, pass an `idempotencyKey`: one key per user action, 1 to 128
visible ASCII characters, and the same request with every repeat. The instance receives the key as the message id of
the call (`Surf-Message-Id`), so a service that deduplicates by message id runs the action once and answers every
repeat with the stored result, also within the two-minute duplicate window. Generated clients take the same
options.

```ts
const key = `whitelist-${crypto.randomUUID()}`; // keep it for the repeats of this action
await nats.call(RolesService.method.whitelist, { userId: 42n, action: WhitelistAction.ADD }, { idempotencyKey: key });
```

Calls reject with these errors:

| Error                   | Cause                                                                                              |
|-------------------------|----------------------------------------------------------------------------------------------------|
| `NatsRemoteError`       | The implementation threw. `type` is the exception class, `remoteMessage` its message.              |
| `NatsNoRespondersError` | No instance serves the method. Only for non-persistent `ANY_INSTANCE` calls. `subject` names it.   |
| `NatsCallTimeoutError`  | No reply or storage confirmation within `timeoutMs`. Carries `subject` and `timeoutMs`.            |
| `NatsRpcError`          | The base class of all three. Thrown directly when JetStream rejects a persistent call, for example because its stream does not exist. |

A request that lacks a required field fails before anything is sent.

### UUIDs

A `surf.types.v1.Uuid` holds 16 bytes. `uuidFromString("0b6f1c2e-6d4f-4d1a-9f0e-2c3b1a7e5d90")` returns such a
message, and `uuidToString(uuid)` formats a message or its 16 bytes as a lowercase UUID string. Both throw a
`RangeError` for input of the wrong form.

### Plain data

`toPlain(schema, message)` converts a message into plain data for JSON, superjson or a JSON column, typed as
`Plain<T>`:

```ts
const plain = toPlain(FindPlayerResponseSchema, response); // { name: "Steve", server: null }
```

- `google.protobuf.Timestamp` becomes a `Date` and a 64-bit integer a `number`. A 64-bit integer outside
  ±(2^53 − 1) throws a `RangeError`, and one with `jstype = JS_STRING` stays a decimal `string`.
- A shared `surf.types.v1` type and `google.protobuf.Duration` get a fixed plain form. Their fields read the
  protobuf default while unset, so a time of 12:00 keeps its zero minute. A number outside its range, such as month
  13 or a 5-byte IP address, throws a `RangeError`.

  | Type                                         | Plain form                                                                          |
  |----------------------------------------------|-------------------------------------------------------------------------------------|
  | `LocalDate`                                  | `2026-11-06`, with a sign for a year below 0 or above 9999: `+12345-01-01`          |
  | `LocalTime`                                  | `12:00:00`, with 3, 6 or 9 fraction digits unless the nanos are 0: `12:00:00.500`   |
  | `LocalDateTime`                              | `2026-11-06T12:00:00`                                                               |
  | `OffsetDateTime`                             | `2026-11-06T13:00:00+01:00`, the local time at the offset, `Z` for offset 0         |
  | `ZonedDateTime`                              | `2026-11-06T13:00:00+01:00[Europe/Berlin]`, no brackets if the zone is the offset   |
  | `Duration`                                   | `PT1M30.25S`, `-PT0.5S`                                                             |
  | `BigDecimal`, `BigInteger`, `Key`, `Uuid`    | the decimal string, the key string, the UUID string                                 |
  | `Component`                                  | the Adventure Gson JSON as a string                                                 |
  | `TextColor`, `ShadowColor`                   | `#rrggbb`, `#rrggbbaa` (CSS order, the alpha byte last)                             |
  | `IpAddress`                                  | `1.2.3.4`, or the compressed IPv6 form of RFC 5952: `2001:db8::1`                   |
  | `InetSocketAddress`                          | `{ address, host, port }`, `address` is `null` for an unresolved address            |
  | `Sound`                                      | `{ name, source, volume, pitch, seed }`, see the note below the table               |
  | `Title`                                      | `{ title, subtitle, times }`, `times` holds three durations, or is `null`           |

  `Sound.source` is a `Sound.Source` number, 1 (`SOURCE_MASTER`) if unset. `Sound.seed` is a decimal `string`,
  because a seed is a 64-bit integer, and `null` for a random seed.
- A `google/protobuf/wrappers.proto` type becomes its value. `google.protobuf.Struct` becomes a `JsonObject`, `Value`
  a `JsonValue`, and `ListValue` a `JsonValue[]`. A `Value` of kind `null_value` becomes `null`.
- An unset field is `null` only where the Kotlin property of the generated type is nullable: an `optional` field
  that is not an enum and has no `[default]`, such as a message field. A `required` field, a field with `[default]` and
  an enum field read their protobuf default instead. Lists and maps are never `null`.
- A oneof becomes `{ case, value }`, or `{ case: null, value: null }` while unset.
- Nested messages, lists, and maps are converted the same way, and map keys become strings. Enums stay numbers,
  bytes stay `Uint8Array`, and `$typeName` and `$unknown` are dropped.

## Wire format

This section describes the messages for NATS clients other than `@slne/surf-api-nats`.

### Message format

Every message carries the header `Content-Type: application/protobuf`. The value is compared case-insensitively,
and parameters after a `;` are ignored. A message without the header, or with another media type, fails. What
happens then depends on the kind of message (see [Errors](#errors)). Header names are case-sensitive: `content-type`
is not `Content-Type`.

The body is the binary Protocol Buffers encoding of a message from the contract: the event message, the request
message of the `rpc`, or its response message. There is no envelope and no type name, because the subject
identifies the message type. An empty body is a valid message with no fields set. It is also the encoding of
`google.protobuf.Empty`.

surf-nats reads messages with these rules:

- Set every `required` field, even when its value is zero or empty, because a message that lacks it fails to
  decode. Leave an `optional` field unset to send `null`. An unset `optional` field with a `[default]` reads as that
  default, and an unset `optional` enum field reads as the enum's zero value.
- Unknown fields are ignored, so a newer sender can add fields. Kotlin does not keep them when it encodes a message
  again.
- An enum number that the reader does not know becomes the zero value, also in lists and maps. Other proto2
  implementations leave such a field unset or drop the list element or map entry instead.
- Kotlin reads `uint32` and `fixed32` as `UInt`, and `uint64` and `fixed64` as `ULong`. A value
  up to 2^32-1 or 2^64-1 keeps its value in both directions. Kotlin writes a `uint32` from 2^31
  as a 10-byte varint and reads the shorter encoding of other implementations.

The shared types have these fields, all of them `required` except `Location.world`, `InetSocketAddress.address`,
`Sound.seed`, and `Title.times`, which are `optional`, the enum field `Sound.source`, and the fields with a default
(`OffsetDateTime.nanos` and every `LocalTime` field default to 0):

| Type                            | Fields                                                                                 |
|---------------------------------|----------------------------------------------------------------------------------------|
| `surf.types.v1.Uuid`            | `value`: 16 bytes, the most significant 8 bytes first (big-endian)                     |
| `surf.types.v1.Component`       | `json`: the JSON that adventure's Gson serializer writes, a string or an object        |
| `surf.types.v1.Key`             | `value`: the key as `namespace:value`                                                  |
| `surf.types.v1.TextColor`       | `rgb`: `0xRRGGBB`, 0 to 16,777,215                                                     |
| `surf.types.v1.ShadowColor`     | `argb`: `0xAARRGGBB` as `fixed32`                                                      |
| `surf.types.v1.Sound`           | `name` (a `Key`), `source` (`Sound.Source`, unset, unspecified, or unknown reads as master), `volume`, `pitch`, `seed` (`optional`) |
| `surf.types.v1.Title`           | `title`, `subtitle` (`Component`s), `times` (`Title.Times` with `fade_in`, `stay`, `fade_out` durations, `optional`) |
| `surf.types.v1.OffsetDateTime`  | `seconds` since the Unix epoch, `nanos` (0 to 999,999,999), `offset_seconds` from UTC  |
| `surf.types.v1.ZonedDateTime`   | `date_time` (an `OffsetDateTime`), `zone_id` such as `Europe/Berlin`                   |
| `surf.types.v1.LocalDate`       | `year`, `month` (1 to 12), `day` (1 to 31)                                             |
| `surf.types.v1.LocalTime`       | `hour`, `minute`, `second`, `nanos`, the empty message is midnight                     |
| `surf.types.v1.LocalDateTime`   | `date` (a `LocalDate`), `time` (a `LocalTime`), no offset or zone                      |
| `surf.types.v1.BigDecimal`      | `value`: Java's `BigDecimal.toString()`, such as `12.50` or `1E+3`, kept as a string |
| `surf.types.v1.BigInteger`      | `value`: decimal digits with an optional `-`, readable with `BigInt(value)`             |
| `surf.types.v1.IpAddress`       | `address`: 4 bytes (IPv4) or 16 bytes (IPv6) in network byte order                     |
| `surf.types.v1.InetSocketAddress` | `address` (an `IpAddress`, `optional`, unset when unresolved), `host`, `port`        |
| `surf.types.paper.v1.Location`  | `world` (a `Uuid`, `optional`), `x`, `y`, `z`, `yaw`, `pitch`                          |
| `surf.types.paper.v1.ItemStack` | `data`: the bytes of Paper's `ItemStack.serializeAsBytes()`                            |

### Subjects

NATS delivers each message by its subject. surf-nats builds a subject from the root `surf`, a token for the kind of
message, and the proto full name, spelled exactly as in the contract:

| What                      | Subject                                  |
|---------------------------|------------------------------------------|
| Event                     | `surf.evt.<message full name>`           |
| Service method            | `surf.rpc.<service full name>.<rpc>`     |
| Persistent service method | `surf.persist.<service full name>.<rpc>` |
| Dead letter               | `surf.dlq.<service full name>`           |
| Instance presence         | `surf.presence.<service full name>`      |

The full name includes the package, which ends with the major version `.v<N>`, so versions 1 and 2 of a contract
never share a subject. `<rpc>` is the name of the `rpc` as written in the contract. Neither `java_package` nor the
names in generated code affect a subject.

Kotlin instances that serve an `ALL_INSTANCES` method with a response message announce themselves
on the presence subject. Each message carries `Surf-Origin` and a `Surf-Presence` header: `join`
when the instance starts, `beat` every 5 seconds and in answer to a `query`, and `leave` when it
stops. A caller treats an instance as running for 15 seconds after its last `join` or `beat`.
Kotlin callers and the TS client use these messages to know when every running instance has
answered. Other external callers neither publish nor need them, but without them they cannot tell
a silent instance from a missing one.

The examples travel on these subjects:

| Contract                                  | Subject                                             |
|-------------------------------------------|-----------------------------------------------------|
| Event `NameChanged` in `surf.profiles.v1` | `surf.evt.surf.profiles.v1.NameChanged`             |
| Method `Lookup` of `RolesService`         | `surf.rpc.surf.roles.v1.RolesService.Lookup`        |
| Persistent method `Whitelist`             | `surf.persist.surf.roles.v1.RolesService.Whitelist` |

Subscribers can match the hierarchy with wildcards, for example `surf.evt.surf.profiles.v1.>` for every event of one
package.

The instances that serve a service subscribe to its non-persistent `ANY_INSTANCE` methods in one queue group, named
after the service full name, whichever client registered them, so each call reaches one of them. They subscribe to
`ALL_INSTANCES` methods without a queue group, so every instance receives each call. Persistent methods share one
durable consumer per service, named `responders`.

### Events

Publish the encoded event message to its subject. Delivery is not guaranteed: instances that are offline miss the
event.

Kotlin listeners can read where an event came from through `natsEventContext().origin`. surf-nats fills it from the
optional `Surf-Origin` header. Set the header to identify your application, for example `Surf-Origin:panel`.
Without it, `origin` is `null`.

To receive events, subscribe to the event subject and decode each body as the event message. Events from surf-nats
carry `Surf-Origin` as `<client name>@<instance id>`.

### Calling a service

The body of a call is the encoded request message of the `rpc`. For `lookup`, that is a `LookupRequest` with
`user_id` set.

How you send a call depends on the method:

| Persistent | Recipients      | Response                | How to call it                                                             |
|------------|-----------------|-------------------------|----------------------------------------------------------------------------|
| no         | `ANY_INSTANCE`  | anything                | NATS request, wait for the reply from one instance                         |
| no         | `ALL_INSTANCES` | `google.protobuf.Empty` | NATS publish, no reply                                                     |
| no         | `ALL_INSTANCES` | a message               | NATS publish with a reply subject, collect one reply per instance          |
| yes        | `ANY_INSTANCE`  | `google.protobuf.Empty` | JetStream publish, wait for the publish acknowledgement                    |
| yes        | `ANY_INSTANCE`  | a message               | JetStream publish with `Surf-Reply-To`, wait for the reply on that subject |

`ANY_INSTANCE` is the default. Persistent methods never use `ALL_INSTANCES`: the Gradle plugin rejects that
combination.

#### Calls to one instance

Send a NATS request to the method's subject, for example `surf.rpc.surf.roles.v1.RolesService.Lookup`. NATS picks
one instance, and its reply comes back to your request.

If no instance serves the method, NATS answers at once with a "no responders" status. If the method takes longer
than your request timeout, you get no reply.

#### Reading a reply

Check the headers of a reply in this order:

| Reply                         | Meaning                                                                                                              |
|-------------------------------|----------------------------------------------------------------------------------------------------------------------|
| Header `Surf-Error`           | The method threw. The header holds the exception class, the body the message as UTF-8 text, at most 4096 characters. |
| Header `Surf-Payload-Ref`     | The result was too large for one message. Load it from the object store (see [Large payloads](#large-payloads)).    |
| Header `Surf-Answer: unknown` | The method answered `Answer.Unknown`. The body is empty.                                                             |
| Any other reply               | The encoded response message, or an empty body for `google.protobuf.Empty`.                                           |

A response message whose fields are all unset also has an empty body. The response type of the `rpc` tells you how
to read it.

#### Calls to all instances without a result

Publish the call without a reply subject. Every instance runs the method, and you get no feedback.

#### Calls to all instances with a result

Every instance answers once, with a known value or with unknown. Collect the replies like this:

1. Subscribe to a reply subject of your own, for example a new inbox from your NATS client.
2. Publish the call with that reply subject.
3. Read the replies as described under [Reading a reply](#reading-a-reply). The first reply with a value is the
   answer, and you can stop listening.
4. Stop after a timeout you choose, for example 5 seconds, the default of Kotlin callers. If no
   reply had a value and every running instance replied, the answer is unknown. If some instances
   threw and none had a value, treat the call as failed. A timeout before every running instance
   replied is a failure as well, because a silent instance may know the answer. Without the
   presence messages (see [Subjects](#subjects)) you cannot tell which instances are running, so
   treat any timeout without a value as a failure.

#### Persistent methods without a result

A persistent call goes to JetStream, which stores it and confirms the storage with a publish acknowledgement. Send
it as a NATS request, because a request to a stream subject returns that acknowledgement, and add a `Nats-Msg-Id`
header, for example `panel-whitelist-42-1718000000`.

Optionally add `Nats-Expected-Stream` with the name of the service's stream, for example
`SURF_PERSIST_surf_roles_v1_RolesService`. JetStream then rejects the call when the subject belongs to another
stream. surf-nats callers always send it.

The acknowledgement looks like `{"stream":"SURF_PERSIST_surf_roles_v1_RolesService","seq":17}`. Only that
acknowledgement means that the call is stored. If you get an error or no acknowledgement, the call may not be
stored. Send it again with the same `Nats-Msg-Id`.

JetStream discards a message whose `Nats-Msg-Id` it has seen within the last two minutes, so a repeated call is
stored once. Send repeats within those two minutes. A repeat sent later is stored as a second call, so protect the
operation with a key of your own if it must not run twice. Use a new `Nats-Msg-Id` for each new call.

To repeat a call that may already have run, for example a persistent call with a result whose reply did not arrive,
send it with a new `Nats-Msg-Id` and the same `Surf-Message-Id` (1 to 128 visible ASCII characters, one per action).
The instance takes the identity of the call from `Surf-Message-Id`, so a service that deduplicates by message id
answers the repeat with the stored result. A repeat with the old `Nats-Msg-Id` would be discarded within the
two-minute window and never answered.

After the acknowledgement, one instance runs the call. If no instance is running, the call waits until one starts.
If the method throws, surf-nats retries it several times and then moves the call to the dead-letter stream (see
[Dead letters](#dead-letters)).

#### Persistent methods with a result

Publish the call to JetStream as described for persistent methods without a result, including the `Nats-Msg-Id`.
Add these headers:

| Header          | Required | Value                                                                                              |
|-----------------|----------|----------------------------------------------------------------------------------------------------|
| `Surf-Reply-To` | yes      | A reply subject you subscribed to before publishing, such as a `_INBOX.` subject                   |
| `Surf-Deadline` | no       | The time after which you no longer need the result (see [Deadlines](#deadlines))                   |
| `Nats-TTL`      | no       | How long JetStream keeps the stored call, for example `60s`. Kotlin callers send their timeout.    |

The instance that runs the call publishes the reply to the subject in `Surf-Reply-To` as a plain NATS message. Read
it as described under [Reading a reply](#reading-a-reply). JetStream does not store the reply: if you stop
listening, the reply is lost.

The instance publishes the reply only to a subject that starts with one of the
`reply-subject-prefixes` of its `config.yml`, by default `_INBOX.`. A call with another reply
subject does not run: the instance dead-letters it and you get no reply. Use the inbox of your NATS
client, or ask the operator to add your prefix.

Without `Surf-Reply-To`, the call still runs, but nobody receives the result.

### Deadlines

A call may carry a `Surf-Deadline` header: a point in time in milliseconds since the Unix epoch. An instance does not
run a call whose deadline has passed (see [Errors](#errors)). Without the header, the instance gives the call the
method's timeout (see [Timeouts](../README.md#timeouts)):

- A non-persistent call gets it counted from the moment the call arrives.
- A persistent call with a result gets it counted from the moment JetStream stored the call, by the clock of the
  NATS server. The time the call waits in the stream or for a free handler counts against it, and redeliveries do not
  restart it.
- A persistent call without a result has no deadline. Kotlin callers send none, because these calls wait in the
  stream until an instance runs them.

Deadlines compare the clocks of different hosts. Keep the clocks of your application and of the NATS servers
synchronized (NTP).

### Large payloads

A message holds at most `max_payload` bytes, 1 MB by default. Larger arguments and results travel through the NATS
object store. The message then has an empty body and a `Surf-Payload-Ref` header with the name of an object that
holds the body.

To send large arguments, store the encoded request message as an object in the right bucket, set
`Surf-Payload-Ref` to the object name, and send an empty body:

| Method                                         | Bucket                          |
|------------------------------------------------|---------------------------------|
| Persistent, response `google.protobuf.Empty`   | `surf-nats-persistent-payloads` |
| All other methods                              | `surf-nats-payloads`            |

To receive a large result, load the object named in `Surf-Payload-Ref` from `surf-nats-payloads`, decode it as the
response message, and delete it. Objects that nobody deletes expire: after 10 minutes in `surf-nats-payloads` and
after 7 days in `surf-nats-persistent-payloads`.

An object may hold at most 32 MiB by default. The JVM instance that serves the call, and the JVM
caller that loads a result, read the size of the object first and reject a larger one without
loading it: the call fails with an error reply naming the limit, and a persistent call without a
result is dead-lettered without redeliveries. The TypeScript client applies the default limit
when it sends and when it loads. Operators change the limit of the JVM with
`max-offloaded-payload-bytes` in the `config.yml` of surf-nats. A bucket also holds at most 1 GiB
in total, and a full bucket rejects new objects.

### Errors

| Problem                                               | Event                        | Non-persistent call     | Persistent, without a result | Persistent, with a result |
|-------------------------------------------------------|------------------------------|-------------------------|------------------------------|---------------------------|
| Missing or unknown `Content-Type`                     | dropped, logged as a warning | reply with `Surf-Error` | dead letter at once          | reply with `Surf-Error`   |
| Body cannot be decoded or lacks a required field      | dropped, logged as a warning | reply with `Surf-Error` | dead letter at once          | reply with `Surf-Error`   |
| Method name unknown                                   | not applicable               | no responders           | retried, then dead letter    | retried, see the note     |
| Method throws                                         | not applicable               | reply with `Surf-Error` | retried, then dead letter    | reply with `Surf-Error`   |
| Deadline passed                                       | not applicable               | dropped                 | dead letter at once          | dropped                   |
| No free handler in time                               | not applicable               | dropped                 | retried, then dead letter    | dropped                   |
| Instance shuts down while the call waits              | not applicable               | dropped                 | retried, then dead letter    | retried, else dropped     |
| `Surf-Reply-To` outside the `reply-subject-prefixes`  | not applicable               | not applicable          | not applicable               | dead letter at once       |

A persistent call with a result to an unknown method is retried until its `Nats-TTL` ends. JetStream then removes it,
so it reaches the dead letters only when it has no `Nats-TTL` or the retries end first (after about 2.5 minutes).
The caller sees a timeout.

A method that throws `dev.slne.surf.nats.rpc.NatsRedeliveryException` reports a temporary failure. A persistent call
with a result is then delivered again after the backoff instead of being answered. It gets a reply with
`Surf-Error` only on its last delivery, or when the next attempt would start after its deadline.

### Dead letters

A dead letter is a persistent call that surf-nats gave up on: one that could not be decoded, a call
with a result whose reply subject is not allowed, a call without a result whose deadline had passed,
or one that failed every retry. A call without a result also fails a delivery when it gets no free
handler or meets an instance that is shutting down. surf-nats publishes it to
`surf.dlq.<service full name>`, which the dead-letter stream of the service stores, and does not
touch it again. The stream is named `SURF_DLQ_` followed by the encoded service full name (see
[Streams and dead letters](../README.md#streams-and-dead-letters)), for example
`SURF_DLQ_surf_roles_v1_RolesService`. Inspect it with the `nats` CLI:

```sh
nats stream view SURF_DLQ_surf_roles_v1_RolesService
```

A dead letter keeps the body and all headers of the call except the `Nats-*` headers. It gets its own `Nats-Msg-Id`,
the dedupe id of the dead-letter publish, and three more headers:

| Header              | Value                                                           |
|---------------------|-----------------------------------------------------------------|
| `Surf-Dead-Subject` | The subject the call was originally published to                |
| `Surf-Error`        | The exception class that made the call fail                     |
| `Surf-Message-Id`   | The identity of the call, its original `Nats-Msg-Id` by default |

Usually the class is the exception that the method threw. surf-nats sets these classes itself:

| `Surf-Error`                                                    | Cause                                                          |
|-----------------------------------------------------------------|----------------------------------------------------------------|
| `dev.slne.surf.nats.rpc.delivery.DeadlineExpiredException`      | The `Surf-Deadline` had passed when the call arrived.          |
| `dev.slne.surf.nats.rpc.delivery.NoHandlerSlotException`        | The last delivery got no free handler.                         |
| `dev.slne.surf.nats.rpc.delivery.RegistrationDrainingException` | The last delivery met an instance that was shutting down.      |
| `java.util.concurrent.TimeoutException`                         | The method ran longer than 10 minutes and surf-nats cancelled it. |

To run the call again, fix the cause and publish the body to the subject in `Surf-Dead-Subject`, as described under
[Persistent methods without a result](#persistent-methods-without-a-result). Use the original `Content-Type` and a
new `Nats-Msg-Id`. Keep `Surf-Message-Id`: the instance takes the identity of the call from it, so a handler that
deduplicates by message id recognizes the replay. Do not copy `Surf-Error`, `Surf-Dead-Subject`, or an old
`Surf-Deadline` into the new message. Keep `Surf-Payload-Ref` if present: its object lives for 7 days from the
original call.

### Header reference

| Header                | You send it | You receive it | Meaning                                                                    |
|-----------------------|-------------|----------------|----------------------------------------------------------------------------|
| `Content-Type`        | yes         | yes            | `application/protobuf`. Required.                                          |
| `Nats-Msg-Id`         | yes         | no             | Id of a persistent call. JetStream discards repeats within two minutes.   |
| `Nats-TTL`            | yes         | no             | Lifetime of a stored persistent call with a result. Optional.              |
| `Nats-Expected-Stream` | yes        | no             | Stream that must store a persistent call. Optional.                       |
| `Surf-Reply-To`       | yes         | no             | Reply subject for the result of a persistent call.                         |
| `Surf-Deadline`       | yes         | no             | Deadline in milliseconds since the Unix epoch. Optional.                   |
| `Surf-Origin`         | yes         | yes            | Identifies the publisher of an event. Optional.                            |
| `Surf-Payload-Ref`    | yes         | yes            | Object in the object store that holds the body.                            |
| `Surf-Sender-Version` | no          | yes            | surf-nats version of the sender, for diagnostics.                          |
| `Surf-Error`          | no          | yes            | Exception class of a failed call. The body holds the message.              |
| `Surf-Answer`         | no          | yes            | `unknown` for `Answer.Unknown`.                                            |
| `Surf-Dead-Subject`   | no          | yes            | Original subject of a dead letter.                                         |
| `Surf-Message-Id`     | yes         | yes            | Identity of a persistent call (idempotency key or replayed identity). Takes precedence over `Nats-Msg-Id`. |
| `Surf-Event-Id`       | yes         | yes            | Identity of an event, equal for every repeat of one event. Optional.       |
| `Surf-Presence`       | no          | no             | `join`, `beat`, `leave` or `query` on the presence subject. Internal.      |
