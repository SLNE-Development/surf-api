@file:OptIn(ExperimentalWasmJsInterop::class)

package dev.slne.surf.nats.js.plain

import dev.slne.surf.nats.js.external.protobuf.DescFieldEnum
import dev.slne.surf.nats.js.external.protobuf.DescFieldMessage
import dev.slne.surf.nats.js.external.protobuf.DescFieldScalar
import dev.slne.surf.nats.js.external.protobuf.reflect.ReflectMessage
import js.objects.Record
import js.objects.recordOf
import js.typedarrays.Uint8Array
import js.typedarrays.toByteArray

/**
 * Converts the shared `surf.types.v1` types and `google.protobuf.Duration` into the plain forms
 * that [dev.slne.surf.nats.js.toPlain] documents.
 *
 * A field of a shared type reads its protobuf default while it is unset, so a message with
 * `hour = 12` and no `minute` converts like one with `minute = 0`. The plain value is `null` only
 * where the Kotlin property of the type is nullable.
 */
internal object SharedTypePlain {
    private const val SOUND_SOURCE_MASTER = 1
    private const val SOUND_SOURCE_UI = 11

    /**
     * Converts [message] if its type is a shared type with a fixed plain form.
     *
     * @return the plain value, or `null` if [message] is of another type
     */
    fun convert(message: ReflectMessage): JsAny? {
        return when (message.desc.typeName) {
            "surf.types.v1.LocalDate" -> localDate(message).toJsString()
            "surf.types.v1.LocalTime" -> localTime(message).toJsString()
            "surf.types.v1.LocalDateTime" -> localDateTime(message).toJsString()
            "surf.types.v1.OffsetDateTime" -> offsetDateTime(message).toJsString()
            "surf.types.v1.ZonedDateTime" -> zonedDateTime(message).toJsString()
            "surf.types.v1.BigDecimal",
            "surf.types.v1.BigInteger",
            "surf.types.v1.Key",
            -> message.text("value").toJsString()

            "surf.types.v1.Component" -> message.text("json").toJsString()
            "surf.types.v1.TextColor" -> {
                PlainFormats.textColor(message.unsigned("rgb")).toJsString()
            }

            "surf.types.v1.ShadowColor" -> {
                PlainFormats.shadowColor(message.unsigned("argb")).toJsString()
            }

            "surf.types.v1.IpAddress" -> ipAddress(message).toJsString()
            "surf.types.v1.InetSocketAddress" -> inetSocketAddress(message)
            "surf.types.v1.Sound" -> sound(message)
            "surf.types.v1.Title" -> title(message)
            "surf.types.v1.Title.Times" -> titleTimes(message)
            "google.protobuf.Duration" -> duration(message).toJsString()
            else -> null
        }
    }

    private fun localDate(date: ReflectMessage): String {
        return PlainFormats.localDate(
            year = date.integer("year"),
            month = date.integer("month"),
            day = date.integer("day"),
        )
    }

    private fun localTime(time: ReflectMessage): String {
        return PlainFormats.localTime(
            hour = time.integer("hour"),
            minute = time.integer("minute"),
            second = time.integer("second"),
            nanos = time.integer("nanos"),
        )
    }

    private fun localDateTime(dateTime: ReflectMessage): String {
        return "${localDate(dateTime.child("date"))}T${localTime(dateTime.child("time"))}"
    }

    private fun offsetDateTime(dateTime: ReflectMessage): String {
        return PlainFormats.offsetDateTime(
            epochSeconds = PlainConverter.safeInteger(dateTime.scalar("seconds")),
            nanos = dateTime.integer("nanos"),
            offsetSeconds = dateTime.integer("offsetSeconds"),
        )
    }

    private fun zonedDateTime(zoned: ReflectMessage): String {
        val dateTime = zoned.child("dateTime")

        return PlainFormats.zonedDateTime(
            epochSeconds = PlainConverter.safeInteger(dateTime.scalar("seconds")),
            nanos = dateTime.integer("nanos"),
            offsetSeconds = dateTime.integer("offsetSeconds"),
            zoneId = zoned.text("zoneId"),
        )
    }

    private fun duration(duration: ReflectMessage): String {
        return PlainFormats.duration(
            seconds = PlainConverter.safeInteger(duration.scalar("seconds")),
            nanos = duration.integer("nanos"),
        )
    }

    private fun ipAddress(address: ReflectMessage): String {
        return PlainFormats.ipAddress(address.bytes("address").toByteArray())
    }

    private fun inetSocketAddress(socket: ReflectMessage): Record<JsString, JsAny?> {
        val plain = recordOf<JsString, JsAny?>()

        plain["address"] = socket.childOrNull("address")?.let { ipAddress(it).toJsString() }
        plain["host"] = socket.text("host").toJsString()
        plain["port"] = socket.integer("port").toJsNumber()

        return plain
    }

    // An unset source, SOURCE_UNSPECIFIED and unknown numbers are SOURCE_MASTER, as on the JVM
    private fun sound(sound: ReflectMessage): Record<JsString, JsAny?> {
        val source = sound.enumNumber("source").takeIf { it in 1..SOUND_SOURCE_UI }
            ?: SOUND_SOURCE_MASTER
        val seed = if (sound.isSet(sound.field("seed"))) {
            PlainConverter.decimal(sound.scalar("seed")).toJsString()
        } else {
            null
        }
        val plain = recordOf<JsString, JsAny?>()

        plain["name"] = sound.child("name").text("value").toJsString()
        plain["source"] = source.toJsNumber()
        plain["volume"] = sound.number("volume").toJsNumber()
        plain["pitch"] = sound.number("pitch").toJsNumber()
        plain["seed"] = seed

        return plain
    }

    private fun title(title: ReflectMessage): Record<JsString, JsAny?> {
        val plain = recordOf<JsString, JsAny?>()

        plain["title"] = title.child("title").text("json").toJsString()
        plain["subtitle"] = title.child("subtitle").text("json").toJsString()
        plain["times"] = title.childOrNull("times")?.let(::titleTimes)

        return plain
    }

    private fun titleTimes(times: ReflectMessage): Record<JsString, JsAny?> {
        val plain = recordOf<JsString, JsAny?>()

        plain["fadeIn"] = duration(times.child("fadeIn")).toJsString()
        plain["stay"] = duration(times.child("stay")).toJsString()
        plain["fadeOut"] = duration(times.child("fadeOut")).toJsString()

        return plain
    }

    private fun ReflectMessage.field(name: String) = desc.fields.first { it.localName == name }

    private fun ReflectMessage.scalar(name: String): Any {
        return get(field(name).unsafeCast<DescFieldScalar>())
    }

    private fun ReflectMessage.text(name: String): String = scalar(name).unsafeCast<String>()

    private fun ReflectMessage.bytes(name: String): Uint8Array<*> {
        return scalar(name).unsafeCast<Uint8Array<*>>()
    }

    // The int32, fixed32 and float fields of the shared types are JS numbers in protobuf-es
    private fun ReflectMessage.number(name: String): Double = scalar(name).unsafeCast<Double>()

    private fun ReflectMessage.integer(name: String): Int = number(name).toInt()

    private fun ReflectMessage.unsigned(name: String): Long = number(name).toLong()

    private fun ReflectMessage.enumNumber(name: String): Int {
        return get(field(name).unsafeCast<DescFieldEnum>())
    }

    private fun ReflectMessage.child(name: String): ReflectMessage {
        return get(field(name).unsafeCast<DescFieldMessage>())
    }

    private fun ReflectMessage.childOrNull(name: String): ReflectMessage? {
        return if (isSet(field(name))) child(name) else null
    }
}
