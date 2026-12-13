@file:OptIn(ExperimentalJsExport::class)

package dev.slne.surf.nats.js

import dev.slne.surf.nats.js.api.MessageSchema
import dev.slne.surf.nats.js.api.ProtoMessage
import dev.slne.surf.nats.js.external.protobuf.reflect.reflect
import dev.slne.surf.nats.js.interop.asDesc
import dev.slne.surf.nats.js.interop.messageOf
import dev.slne.surf.nats.js.plain.PlainConverter

/**
 * Converts a protobuf-es [message] of [schema] into plain data that JSON and superjson can carry.
 *
 * - `google.protobuf.Timestamp` becomes a `Date` and a 64-bit integer a number, or a decimal string
 *   with `jstype = JS_STRING`.
 * - A shared `surf.types.v1` type and `google.protobuf.Duration` get a fixed plain form, see
 *   `external-callers.md`: dates and times as ISO-8601 strings, durations as ISO-8601 durations,
 *   `BigDecimal` and `BigInteger` as decimal strings, `Key` and `Uuid` as strings, colors as hex
 *   strings, the `Sound` seed as a decimal string. Their fields read the protobuf default while
 *   unset, so a time of 12:00 keeps its zero minute.
 * - A `google/protobuf/wrappers.proto` type becomes its value. `google.protobuf.Struct`, `Value`
 *   and `ListValue` become JSON values, and a `Value` of kind `null_value` or without a kind
 *   becomes `null`.
 * - An unset field is `null` only where the Kotlin property of the generated type is nullable: an
 *   `optional` field that is not an enum and has no `[default]`, such as a message field. A
 *   `required` field, a field with `[default]` and an enum field read their protobuf default
 *   instead. Lists and maps are never `null`.
 * - A oneof becomes `{ case, value }` with the local field name as `case`, or
 *   `{ case: null, value: null }` while unset.
 * - Nested messages, lists and maps are converted the same way, and map keys become strings. Enums
 *   stay numbers, bytes stay `Uint8Array`, and messages lose `$typeName` and `$unknown`.
 *
 * TypeScript callers see the result typed as `Plain<T>` from `index.d.mts`.
 *
 * ```ts
 * const plain = toPlain(FindPlayerResponseSchema, response); // { name: "Steve", server: null }
 * ```
 *
 * @return the plain value, `null` only for a `google.protobuf.Value` of kind `null_value` or
 * without a kind
 * @throws IllegalArgumentException if [message] is not a message of [schema]
 * @throws RangeError if a 64-bit integer is outside the safe integer range of a number (±(2^53 −
 * 1)), a timestamp is outside the range of a `Date`, a UUID does not have 16 bytes or a shared type
 * holds a number outside its range, such as month 13
 */
@JsExport
fun toPlain(schema: MessageSchema, message: ProtoMessage): Any? {
    val desc = schema.asDesc()
    val typed = requireNotNull(
        messageOf(
            desc,
            message,
        ),
    ) { "Expected a message of ${desc.typeName}" }

    return PlainConverter.message(reflect(desc, typed))
}
