package dev.slne.surf.nats.js

import dev.slne.surf.nats.js.external.protobuf.create
import dev.slne.surf.nats.js.fixtures.PlainSharedTypesSchema
import dev.slne.surf.nats.js.fixtures.fromJsonString
import kotlin.test.Test
import kotlin.test.assertEquals

class ToPlainSharedTypesTest {

    private fun plainJson(json: String): String {
        val message = fromJsonString(PlainSharedTypesSchema, json)

        return JSON.stringify(toPlain(PlainSharedTypesSchema, message))
    }

    private fun plainJsonOf(field: String, json: String): String {
        return plainJson("""{"$field":$json}""")
    }

    private fun expectedWith(field: String? = null, plain: String = "null"): String {
        val singular = SINGULAR_FIELDS.map { name ->
            """"$name":${if (name == field) plain else "null"}"""
        }

        return singular.joinToString(
            separator = ",",
            prefix = "{",
            postfix = ""","dates":[],"keys":{}}""",
        )
    }

    @Test
    fun everySharedTypeBecomesItsPlainForm() {
        val json = """
            {"date":{"year":2026,"month":11,"day":6},
             "time":{"hour":12,"minute":0,"second":0,"nanos":0},
             "dateTime":{"date":{"year":2026,"month":11,"day":6},
                         "time":{"hour":9,"minute":5,"second":7,"nanos":120000000}},
             "offsetDateTime":{"seconds":"1793966400","nanos":123000000,"offsetSeconds":3600},
             "zonedDateTime":{"dateTime":{"seconds":"1793966400","offsetSeconds":3600},
                              "zoneId":"Europe/Berlin"},
             "bigDecimal":{"value":"12.50"},
             "bigInteger":{"value":"-123456789012345678901234567890"},
             "key":{"value":"minecraft:stone"},
             "component":{"json":"{\"text\":\"hi\"}"},
             "textColor":{"rgb":16711680},
             "shadowColor":{"argb":2164195583},
             "ipAddress":{"address":"AQIDBA=="},
             "socketAddress":{"address":{"address":"AQIDBA=="},"host":"example.com","port":25565},
             "sound":{"name":{"value":"minecraft:entity.experience_orb.pickup"},
                      "source":"SOURCE_PLAYER","volume":1,"pitch":0.5,"seed":"42"},
             "title":{"title":{"json":"\"A\""},"subtitle":{"json":"\"B\""},
                      "times":{"fadeIn":"0.5s","stay":"3s","fadeOut":"0s"}},
             "uuid":{"value":"$UUID_BASE64"},
             "duration":"90.250s",
             "dates":[{"year":-44,"month":3,"day":15},{"year":12345,"month":1,"day":1}],
             "keys":{"a":{"value":"minecraft:dirt"}}}
        """.trimIndent()

        val expected = """
            {"date":"2026-11-06","time":"12:00:00","dateTime":"2026-11-06T09:05:07.120",
            "offsetDateTime":"2026-11-06T13:00:00.123+01:00",
            "zonedDateTime":"2026-11-06T13:00:00+01:00[Europe/Berlin]",
            "bigDecimal":"12.50","bigInteger":"-123456789012345678901234567890",
            "key":"minecraft:stone","component":"{\"text\":\"hi\"}","textColor":"#ff0000",
            "shadowColor":"#ff00ff80","ipAddress":"1.2.3.4",
            "socketAddress":{"address":"1.2.3.4","host":"example.com","port":25565},
            "sound":{"name":"minecraft:entity.experience_orb.pickup","source":8,"volume":1,
            "pitch":0.5,"seed":"42"},
            "title":{"title":"\"A\"","subtitle":"\"B\"",
            "times":{"fadeIn":"PT0.5S","stay":"PT3S","fadeOut":"PT0S"}},
            "uuid":"$UUID","duration":"PT1M30.25S","dates":["-0044-03-15","+12345-01-01"],
            "keys":{"a":"minecraft:dirt"}}
        """.trimIndent().replace("\n", "")
        assertEquals(expected, plainJson(json))
    }

    @Test
    fun aTimeKeepsItsZeroFieldsWhetherTheyAreSetOrNot() {
        val noon = expectedWith(field = "time", plain = """"12:00:00"""")

        assertEquals(
            noon,
            plainJsonOf(field = "time", json = """{"hour":12,"minute":0,"second":0,"nanos":0}"""),
        )
        assertEquals(noon, plainJsonOf(field = "time", json = """{"hour":12}"""))
        assertEquals(
            expectedWith(field = "time", plain = """"00:00:00""""),
            plainJsonOf(field = "time", json = "{}"),
        )
        assertEquals(
            expectedWith(field = "time", plain = """"00:00:00.000000001""""),
            plainJsonOf(field = "time", json = """{"nanos":1}"""),
        )
    }

    @Test
    fun anUnsetSharedTypeIsNull() {
        assertEquals(
            expectedWith(),
            JSON.stringify(toPlain(PlainSharedTypesSchema, create(PlainSharedTypesSchema))),
        )
    }

    @Test
    fun aFieldIsNullOnlyWhereTheKotlinPropertyIsNullable() {
        assertEquals(
            expectedWith(
                field = "socketAddress",
                plain = """{"address":null,"host":"example.com","port":0}""",
            ),
            plainJsonOf(field = "socketAddress", json = """{"host":"example.com","port":0}"""),
        )
        assertEquals(
            expectedWith(
                field = "title",
                plain = """{"title":"\"A\"","subtitle":"\"B\"","times":null}""",
            ),
            plainJsonOf(
                field = "title",
                json = """{"title":{"json":"\"A\""},"subtitle":{"json":"\"B\""}}""",
            ),
        )

        val sound = """{"name":{"value":"minecraft:a"},"volume":1,"pitch":1"""
        val master = """{"name":"minecraft:a","source":1,"volume":1,"pitch":1,"seed":null}"""

        assertEquals(
            expectedWith(field = "sound", plain = master),
            plainJsonOf(field = "sound", json = "$sound}"),
        )
        assertEquals(
            expectedWith(field = "sound", plain = master),
            plainJsonOf(field = "sound", json = """$sound,"source":"SOURCE_UNSPECIFIED"}"""),
        )
    }

    @Test
    fun aSoundSeedKeepsAll64BitsAsDecimalString() {
        val seed = "-6917529027641081856"
        val sound = """{"name":{"value":"minecraft:a"},"volume":1,"pitch":1,"seed":"$seed"}"""
        val plain = """{"name":"minecraft:a","source":1,"volume":1,"pitch":1,"seed":"$seed"}"""

        assertEquals(
            expectedWith(field = "sound", plain = plain),
            plainJsonOf(field = "sound", json = sound),
        )
    }

    @Test
    fun anIpv6AddressIsCompressed() {
        assertEquals(
            expectedWith(field = "ipAddress", plain = """"::1""""),
            plainJsonOf(field = "ipAddress", json = """{"address":"AAAAAAAAAAAAAAAAAAAAAQ=="}"""),
        )
    }

    private companion object {
        const val UUID = "00112233-4455-6677-8899-aabbccddeeff"
        const val UUID_BASE64 = "ABEiM0RVZneImaq7zN3u/w=="

        val SINGULAR_FIELDS = listOf(
            "date",
            "time",
            "dateTime",
            "offsetDateTime",
            "zonedDateTime",
            "bigDecimal",
            "bigInteger",
            "key",
            "component",
            "textColor",
            "shadowColor",
            "ipAddress",
            "socketAddress",
            "sound",
            "title",
            "uuid",
            "duration",
        )
    }
}
