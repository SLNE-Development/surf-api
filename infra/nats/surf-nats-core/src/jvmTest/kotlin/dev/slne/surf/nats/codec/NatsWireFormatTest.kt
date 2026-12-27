@file:OptIn(ExperimentalSerializationApi::class)

package dev.slne.surf.nats.codec

import dev.slne.surf.nats.TEST_UUID
import dev.slne.surf.nats.everything
import dev.slne.surf.nats.protocol.ProtocolHeaders
import dev.slne.surf.nats.test.proto.v1.*
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.MissingFieldException
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import dev.slne.surf.nats.test.proto.v2.VersionedChanged as VersionedChangedV2

/**
 * Pins the bytes of messages to those that `kotlinx-serialization-protobuf` 1.12.0 wrote, so that
 * another version of the library still exchanges messages with peers that run it.
 */
class NatsWireFormatTest {

    private fun <T> decode(serializer: KSerializer<T>, hex: String): T {
        return NatsCodec.decode(
            serializer,
            hex.hexToByteArray(),
            ProtocolHeaders.PROTOBUF_CONTENT_TYPE,
        )
    }

    private fun <T> assertWireFormat(serializer: KSerializer<T>, value: T, hex: String) {
        assertEquals(hex, NatsCodec.encode(serializer, value).toHexString())
        assertEquals(value, decode(serializer, hex))
    }

    private fun everythingHex(choice: String = "a00109", defaulted: String = "d80108"): String {
        return listOf(
            "08f9ffffffffffffffff01",
            "1080808080808080808001",
            "18ffffffffffffffffff01",
            "20ffffffffffffffffff01",
            "28a9b4de75",
            "35ffffffff",
            "39ffffffffffffffff",
            "45d6ffffff",
            "490000000000ffffff",
            "5001",
            "59000000000000d03f",
            "650000c03f",
            "6a0473757266",
            "7203010203",
            "7a01617a0162",
            "8201050a016110018201050a01621002",
            "8a010d0a066e65737465641203010203",
            "900102",
            choice,
            "aa01080880e2cfaa06107b",
            "b2011608ffffffffffffffffff011080b6ca91feffffffff01",
            "ba01120a10123e4567e89b12d3a456426614174000",
            "c201090a072268656c6c6f22",
            "ca010b0a09737572663a6e617473",
            "d201056d61796265",
            defaulted,
            "e201050a03746167",
            "ea010e0a0c6e756c6c61626c652d746167",
            "f201070a056669727374",
            "f2010b0a067365636f6e64120104",
            "fa010e0805120a0a0562792d6964120105",
        ).joinToString("")
    }

    @Test
    fun `scalars, lists, maps, nested messages, a uuid and a timestamp keep their bytes`() {
        assertWireFormat(Everything.serializer(), everything(), everythingHex())
        assertWireFormat(
            ProfileUpdated.serializer(),
            ProfileUpdated(TEST_UUID),
            "0a120a10123e4567e89b12d3a456426614174000",
        )
    }

    @Test
    fun `default values are left out`() {
        assertWireFormat(Heartbeat.serializer(), Heartbeat(), "")
        assertWireFormat(
            Everything.serializer(),
            everything().copy(defaulted = 7),
            everythingHex(defaulted = ""),
        )
    }

    @Test
    fun `a oneof case holding the default of its type is written`() {
        assertWireFormat(
            Everything.serializer(),
            everything().copy(choice = Everything.Choice.Number(0)),
            everythingHex(choice = "a00100"),
        )
        assertWireFormat(
            Everything.serializer(),
            everything().copy(choice = Everything.Choice.Text("")),
            everythingHex(choice = "9a0100"),
        )
    }

    @Test
    fun `an unknown field is skipped`() {
        val newer = "0a0568656c6c6f1003"

        assertWireFormat(
            VersionedChangedV2.serializer(),
            VersionedChangedV2("hello", revision = 3),
            newer,
        )
        assertEquals(VersionedChanged("hello"), decode(VersionedChanged.serializer(), newer))
    }

    @Test
    fun `an unknown enum number decodes to the zero entry`() {
        val wide = WideColorHolder(
            color = WideColor.PURPLE,
            maybeColor = WideColor.PURPLE,
            colors = listOf(WideColor.PURPLE, WideColor.RED),
            colorsByName = mapOf("unknown" to WideColor.PURPLE, "known" to WideColor.BLUE),
        )
        val hex = "0804100418041801220b0a07756e6b6e6f776e100422090a056b6e6f776e1003"
        val narrowed = ColorHolder(
            color = Color.UNSPECIFIED,
            maybeColor = Color.UNSPECIFIED,
            colors = listOf(Color.UNSPECIFIED, Color.RED),
            colorsByName = mapOf("unknown" to Color.UNSPECIFIED, "known" to Color.BLUE),
        )

        assertWireFormat(WideColorHolder.serializer(), wide, hex)
        assertEquals(narrowed, decode(ColorHolder.serializer(), hex))
    }

    @Test
    fun `a missing required field is rejected`() {
        val exception = assertFailsWith<MissingFieldException> { decode(Created.serializer(), "") }

        assertEquals(listOf("id"), exception.missingFields)
    }

    @Test
    fun `malformed and truncated input is a serialization error`() {
        val payloads = mapOf(
            "a varint that ends early" to "08ff",
            "a varint of more than 64 bits" to "08ffffffffffffffffffffff01",
            "a length beyond the input" to "6a05",
            "a negative length" to "6affffffff0f",
            "a truncated fixed32" to "35ffff",
            "a truncated fixed64" to "39ffffffff",
            "a truncated nested message" to "8a010d0a066e65",
            "a truncated map entry" to "8201050a0161",
            "the field number 0" to "0001",
            "a group wire type" to "0b",
            "an undefined wire type" to "0f",
            "another wire type than the field has" to "0a0100",
        )

        for ((description, hex) in payloads) {
            assertFailsWith<SerializationException>(description) {
                decode(Everything.serializer(), hex)
            }
        }
    }
}
