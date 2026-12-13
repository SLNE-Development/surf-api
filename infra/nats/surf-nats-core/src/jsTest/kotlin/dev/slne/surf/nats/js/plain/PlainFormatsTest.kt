package dev.slne.surf.nats.js.plain

import js.errors.RangeError
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlainFormatsTest {

    @Test
    fun aYearOutsideFourDigitsCarriesASign() {
        assertEquals("0000-01-01", PlainFormats.localDate(year = 0, month = 1, day = 1))
        assertEquals("9999-12-31", PlainFormats.localDate(year = 9999, month = 12, day = 31))
        assertEquals("+10000-01-01", PlainFormats.localDate(year = 10000, month = 1, day = 1))
        assertEquals("-0001-01-01", PlainFormats.localDate(year = -1, month = 1, day = 1))
    }

    @Test
    fun theFractionOfATimeHasThreeSixOrNineDigits() {
        assertEquals("23:59:58", time(hour = 23, minute = 59, second = 58, nanos = 0))
        assertEquals("00:00:00.500", time(nanos = 500_000_000))
        assertEquals("00:00:00.000100", time(nanos = 100_000))
        assertEquals("00:00:00.123456789", time(nanos = 123_456_789))
    }

    @Test
    fun anOffsetDateTimeShowsTheLocalTimeAndTheOffset() {
        assertEquals(
            "1970-01-01T00:00:00Z",
            PlainFormats.offsetDateTime(epochSeconds = 0, nanos = 0, offsetSeconds = 0),
        )
        assertEquals(
            "1969-12-31T21:30:00-02:30",
            PlainFormats.offsetDateTime(epochSeconds = 0, nanos = 0, offsetSeconds = -9_000),
        )
        assertEquals(
            "1970-01-01T05:00:01.000000001+05:00:01",
            PlainFormats.offsetDateTime(epochSeconds = 0, nanos = 1, offsetSeconds = 18_001),
        )
    }

    @Test
    fun aZoneThatRepeatsTheOffsetIsNotShownTwice() {
        assertEquals("1970-01-01T02:00:00+02:00", zoned(offsetSeconds = 7_200, zoneId = "+02:00"))
        assertEquals("1970-01-01T00:00:00Z", zoned(offsetSeconds = 0, zoneId = "Z"))
        assertEquals("1970-01-01T00:00:00Z[UTC]", zoned(offsetSeconds = 0, zoneId = "UTC"))
    }

    @Test
    fun aDurationIsFormattedLikeIso8601() {
        assertEquals("PT0S", PlainFormats.duration(seconds = 0, nanos = 0))
        assertEquals("PT0.000000001S", PlainFormats.duration(seconds = 0, nanos = 1))
        assertEquals("PT1M", PlainFormats.duration(seconds = 60, nanos = 0))
        assertEquals("PT48H0.5S", PlainFormats.duration(seconds = 172_800, nanos = 500_000_000))
        assertEquals("-PT1H1M1.5S", PlainFormats.duration(seconds = -3_661, nanos = -500_000_000))
        assertEquals("-PT0.25S", PlainFormats.duration(seconds = 0, nanos = -250_000_000))
    }

    @Test
    fun anIpv6AddressUsesTheCompressedFormOfRfc5952() {
        assertEquals("2001:db8::1", ipv6("2001:0db8:0000:0000:0000:0000:0000:0001"))
        assertEquals("::", ipv6("0:0:0:0:0:0:0:0"))
        assertEquals("1::", ipv6("1:0:0:0:0:0:0:0"))
        assertEquals("1:0:2:3:4:5:6:7", ipv6("1:0:2:3:4:5:6:7"))
        assertEquals("1:0:0:2::3", ipv6("1:0:0:2:0:0:0:3"))
    }

    @Test
    fun aColorUsesLowercaseHexDigits() {
        assertEquals("#000000", PlainFormats.textColor(0))
        assertEquals("#0a0b0c", PlainFormats.textColor(0x0A0B0C))
        assertEquals("#00000000", PlainFormats.shadowColor(0))
        assertEquals("#0a0b0cff", PlainFormats.shadowColor(0xFF0A0B0CL))
    }

    @Test
    fun aValueTheJvmReaderRejectsIsRejected() {
        assertFailsWith<RangeError> {
            PlainFormats.localDate(year = 2026, month = 13, day = 1)
        }
        assertFailsWith<RangeError> { time(hour = 24) }
        assertFailsWith<RangeError> {
            PlainFormats.offsetDateTime(epochSeconds = 0, nanos = 1_000_000_000, offsetSeconds = 0)
        }
        assertFailsWith<RangeError> { PlainFormats.offset(64_801) }
        assertFailsWith<RangeError> { PlainFormats.duration(seconds = 1, nanos = -1) }
        assertFailsWith<RangeError> { PlainFormats.ipAddress(ByteArray(5)) }
        assertFailsWith<RangeError> { PlainFormats.textColor(0x1000000) }
        assertFailsWith<RangeError> { PlainFormats.shadowColor(-1) }
    }

    private fun time(hour: Int = 0, minute: Int = 0, second: Int = 0, nanos: Int = 0): String {
        return PlainFormats.localTime(hour = hour, minute = minute, second = second, nanos = nanos)
    }

    private fun zoned(offsetSeconds: Int, zoneId: String): String {
        return PlainFormats.zonedDateTime(
            epochSeconds = 0,
            nanos = 0,
            offsetSeconds = offsetSeconds,
            zoneId = zoneId,
        )
    }

    private fun ipv6(groups: String): String {
        val bytes = ByteArray(16)

        for ((index, group) in groups.split(':').withIndex()) {
            val value = group.toInt(16)
            bytes[2 * index] = (value shr 8).toByte()
            bytes[2 * index + 1] = value.toByte()
        }

        return PlainFormats.ipAddress(bytes)
    }
}
