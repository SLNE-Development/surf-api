@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.api.serialization.java.datetime.datetime.offset

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.cbor.Cbor
import kotlinx.serialization.json.Json
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OffsetDateTimeSerializerTest {

    private val value = LocalDateTime.of(2026, 11, 21, 13, 37, 42, 123_456_789)
        .atOffset(ZoneOffset.ofHoursMinutes(5, 30))

    @Test
    fun `json keeps the offset and the nanoseconds`() {
        val json = Json.encodeToString(OffsetDateTimeSerializer, value)

        assertEquals("\"2026-11-21T13:37:42.123456789+05:30\"", json)
        assertEquals(value, Json.decodeFromString(OffsetDateTimeSerializer, json))
    }

    @Test
    fun `cbor keeps the offset and the nanoseconds`() {
        val bytes = Cbor.encodeToByteArray(OffsetDateTimeSerializer, value)

        assertEquals(value, Cbor.decodeFromByteArray(OffsetDateTimeSerializer, bytes))
    }

    @Test
    fun `a 3x epoch second is not read`() {
        assertFailsWith<SerializationException> {
            Json.decodeFromString(OffsetDateTimeSerializer, "1700000000")
        }
    }

    @Test
    fun `text that is not an offset date time throws a SerializationException`() {
        assertFailsWith<SerializationException> {
            Json.decodeFromString(OffsetDateTimeSerializer, "\"2026-11-21T13:37:42\"")
        }
        assertFailsWith<SerializationException> {
            Json.decodeFromString(OffsetDateTimeSerializer, "\"yesterday\"")
        }
    }
}
