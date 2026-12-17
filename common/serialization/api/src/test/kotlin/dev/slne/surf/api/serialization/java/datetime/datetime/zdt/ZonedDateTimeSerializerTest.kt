@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.java.datetime.datetime.zdt

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ZonedDateTimeSerializerTest {

    private val berlin = ZoneId.of("Europe/Berlin")
    private val value = ZonedDateTime.of(2026, 11, 21, 13, 37, 42, 123_456_789, berlin)

    @Test
    fun `json keeps the zone, the offset and the nanoseconds`() {
        val json = Json.encodeToString(ZonedDateTimeSerializer, value)

        assertEquals("\"2026-11-21T13:37:42.123456789+01:00[Europe/Berlin]\"", json)
        assertEquals(value, Json.decodeFromString(ZonedDateTimeSerializer, json))
    }

    @Test
    fun `cbor keeps the zone, the offset and the nanoseconds`() {
        val bytes = Cbor.encodeToByteArray(ZonedDateTimeSerializer, value)

        assertEquals(value, Cbor.decodeFromByteArray(ZonedDateTimeSerializer, bytes))
    }

    @Test
    fun `the later offset of a daylight saving overlap survives`() {
        val overlap = LocalDateTime.of(2026, 10, 25, 2, 30)
        val earlier = ZonedDateTime.ofLocal(overlap, berlin, ZoneOffset.ofHours(2))
        val later = ZonedDateTime.ofLocal(overlap, berlin, ZoneOffset.ofHours(1))

        for (original in listOf(earlier, later)) {
            val json = Json.encodeToString(ZonedDateTimeSerializer, original)

            assertEquals(original, Json.decodeFromString(ZonedDateTimeSerializer, json))
        }
    }

    @Test
    fun `a zone that is a plain offset survives`() {
        val original = ZonedDateTime.of(2026, 11, 21, 13, 37, 42, 1, ZoneOffset.ofHours(-3))
        val json = Json.encodeToString(ZonedDateTimeSerializer, original)

        assertEquals(original, Json.decodeFromString(ZonedDateTimeSerializer, json))
    }

    @Test
    fun `a 3x epoch second is not read`() {
        assertFailsWith<SerializationException> {
            Json.decodeFromString(ZonedDateTimeSerializer, "1700000000")
        }
    }

    @Test
    fun `text that is not a zoned date time throws a SerializationException`() {
        val unknownZone = "\"2026-11-21T13:37:42+01:00[Nowhere/Land]\""

        assertFailsWith<SerializationException> {
            Json.decodeFromString(ZonedDateTimeSerializer, unknownZone)
        }
        assertFailsWith<SerializationException> {
            Json.decodeFromString(ZonedDateTimeSerializer, "\"yesterday\"")
        }
    }
}
