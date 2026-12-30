package dev.slne.surf.api.paper.server.impl.inventory.temporary

import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.util.*
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPInputStream
import kotlin.test.*

/**
 * Checks the stored form of temporary inventory sessions over opaque per-slot bytes, without a
 * server.
 */
class TemporaryInventoryFormatTest {

    @Test
    fun `a session survives a round trip`() {
        val session = session(
            slots = listOf(bytes(1, 2, 3), bytes(4), bytes(5, 6)),
            selectedSlot = 4,
            state = bytes(9, 8, 7),
        )

        val decoded = roundTrip(StoredEntry(listOf(session), emptyList())).sessions.single()

        assertEquals(session.id, decoded.id)
        assertEquals("ProtectPlugin", decoded.owner)
        assertEquals("protect:region_edit", decoded.key)
        assertEquals(4, decoded.selectedSlot)
        assertSlots(listOf(bytes(1, 2, 3), bytes(4), bytes(5, 6)), decoded.slots.unpack())
        assertContentEquals(bytes(9, 8, 7), decoded.state)
    }

    @Test
    fun `empty slots stay empty`() {
        val session = session(slots = listOf(EMPTY, bytes(1), EMPTY, EMPTY))

        val decoded = roundTrip(StoredEntry(listOf(session), emptyList())).sessions.single()

        assertSlots(listOf(EMPTY, bytes(1), EMPTY, EMPTY), decoded.slots.unpack())

        val restored = decoded.planRestore(slotCount = 4) { it.first().toInt() }
        assertEquals(listOf(null, 1, null, null), restored.items)
        assertTrue(restored.unreadable.isEmpty())
    }

    @Test
    fun `fewer stored slots than the server has leave the extra slots empty`() {
        val session = session(slots = listOf(bytes(1), bytes(2)))

        val restored = roundTrip(StoredEntry(listOf(session), emptyList()))
            .sessions
            .single()
            .planRestore(slotCount = 4) { it.first().toInt() }

        assertEquals(listOf(1, 2, null, null), restored.items)
        assertTrue(restored.unreadable.isEmpty())
    }

    @Test
    fun `more stored slots than the server has keep the extra items stored`() {
        val session = session(slots = listOf(bytes(1), bytes(2), EMPTY, bytes(4)))

        val restored = roundTrip(StoredEntry(listOf(session), emptyList()))
            .sessions
            .single()
            .planRestore(slotCount = 2) { it.first().toInt() }

        assertEquals(listOf(1, 2), restored.items)
        assertEquals(listOf(3), restored.unreadable.map { it.slot })
        assertContentEquals(bytes(4), restored.unreadable.single().bytes)
    }

    @Test
    fun `an unreadable slot stays stored after the session ends`() {
        val session = session(slots = listOf(bytes(1), bytes(UNREADABLE), bytes(3)))
        val entry = roundTrip(StoredEntry(listOf(session), emptyList()))

        val restored = entry.sessions.single().planRestore(slotCount = 3, read = ::readOrFail)
        val remaining = roundTrip(entry.withoutSession(session.id, restored.unreadable))

        assertEquals(listOf(1, null, 3), restored.items)
        assertTrue(remaining.sessions.isEmpty())

        val retained = remaining.retainedSlots.single()
        assertEquals(session.id, retained.sessionId)
        assertEquals(1, retained.slot)
        assertContentEquals(bytes(UNREADABLE), retained.bytes)
    }

    @Test
    fun `retained slots survive the next session`() {
        val retained = RetainedSlot(UUID.randomUUID(), slot = 7, bytes = bytes(UNREADABLE))
        val next = session(slots = listOf(bytes(1)))

        val decoded = roundTrip(StoredEntry(listOf(next), listOf(retained)))

        assertEquals(next.id, decoded.sessions.single().id)
        assertEquals(7, decoded.retainedSlots.single().slot)
    }

    @Test
    fun `an entry without sessions and retained slots is empty`() {
        val session = session(slots = listOf(bytes(1)))
        val entry = StoredEntry(listOf(session), emptyList())

        assertTrue(entry.withoutSession(session.id, emptyList()).isEmpty)
    }

    @Test
    fun `a newer format version is reported, not read`() {
        val newer = ByteArrayOutputStream().also { buffer ->
            DataOutputStream(buffer).use { output ->
                output.writeInt(TemporaryInventoryFormat.VERSION + 1)
                output.writeUTF("written by a later surf-api")
            }
        }.toByteArray()

        val decoded = TemporaryInventoryFormat.decode(newer)

        assertIs<DecodedEntry.UnknownVersion>(decoded)
        assertEquals(TemporaryInventoryFormat.VERSION + 1, decoded.version)
    }

    @Test
    fun `an entry of version 1 restores its session`() {
        val entry = supported(VERSION_1_ENTRY)
        val restored = entry.sessions.single().planRestore(slotCount = 4, read = ::gunzip)

        assertEquals(listOf(1, null, 2, 3), restored.items)
        assertTrue(restored.unreadable.isEmpty())
        assertContentEquals(bytes(9, 8), entry.sessions.single().state)
    }

    @Test
    fun `an entry of version 1 is written in version 2 without a loss`() {
        val entry = supported(VERSION_1_ENTRY)
        val written = TemporaryInventoryFormat.encode(entry)
        val reread = supported(written)

        assertEquals(2, ByteBuffer.wrap(written).getInt())
        assertEquals(3, reread.sessions.single().selectedSlot)
        assertEquals(
            listOf(1, null, 2, 3),
            reread.sessions.single().planRestore(slotCount = 4, read = ::gunzip).items,
        )
        assertEquals(7, reread.retainedSlots.single().slot)
        assertContentEquals(entry.retainedSlots.single().bytes, reread.retainedSlots.single().bytes)
    }

    @Test
    fun `writing the state copies the compressed slots`() {
        val session = session(slots = listOf(bytes(1), bytes(2)))
        val withState = session.withState(bytes(9))
        val reread = roundTrip(StoredEntry(listOf(withState), emptyList())).sessions.single()

        assertSame(session.slots, withState.slots)
        assertContentEquals(session.slots.compressed, reread.slots.compressed)
    }

    @Test
    fun `a truncated slot block is reported`() {
        val block = SlotBlock.pack(listOf(ByteArray(4096) { it.toByte() }))

        for (length in listOf(0, 1, block.compressed.size / 2, block.compressed.size - 1)) {
            val truncated = SlotBlock(block.size, block.compressed.copyOf(length))

            assertFailsWith<IOException>("length $length") { truncated.unpack() }
        }
    }

    @Test
    fun `a slot block with a wrong checksum is reported`() {
        val block = SlotBlock.pack(listOf(bytes(1, 2, 3)))
        val compressed = block.compressed.copyOf()
        compressed[compressed.lastIndex] = (compressed.last() + 1).toByte()

        assertFailsWith<IOException> { SlotBlock(block.size, compressed).unpack() }
    }

    @Test
    fun `a slot block that unpacks to another size than stated is reported`() {
        val block = SlotBlock.pack(listOf(ByteArray(1_000_000)))

        for (size in listOf(-1, 0, 16, block.size - 1, block.size + 1, Int.MAX_VALUE)) {
            val damaged = SlotBlock(size, block.compressed)

            assertFailsWith<IOException>("size $size") { damaged.unpack() }
        }
    }

    @Test
    fun `a slot block with a damaged slot length is reported`() {
        val content = ByteBuffer.allocate(8)
            .putInt(1)
            .putInt(Int.MAX_VALUE)
            .array()
        val compressed = ByteArrayOutputStream()
        DeflaterOutputStream(compressed).use { it.write(content) }

        val damaged = SlotBlock(content.size, compressed.toByteArray())

        assertFailsWith<IOException> { damaged.unpack() }
    }

    @Test
    fun `a damaged length is reported as malformed`() {
        for (version in 1..2) {
            val hugeSessionCount = ByteBuffer.allocate(8)
                .putInt(version)
                .putInt(Int.MAX_VALUE)
                .array()

            assertFailsWith<IOException> { TemporaryInventoryFormat.decode(hugeSessionCount) }
        }
    }

    @Test
    fun `a stored session is found by its id`() {
        val session = session(slots = listOf(bytes(1)))
        val entry = StoredEntry(listOf(session), emptyList())

        assertEquals(session.id, entry.session(session.id)?.id)
        assertNull(entry.session(UUID.randomUUID()))
    }

    private fun supported(bytes: ByteArray): StoredEntry {
        val decoded = TemporaryInventoryFormat.decode(bytes)

        return assertIs<DecodedEntry.Supported>(decoded).entry
    }

    private fun gunzip(bytes: ByteArray): Int {
        return GZIPInputStream(bytes.inputStream()).use { it.read() }
    }

    private fun roundTrip(entry: StoredEntry): StoredEntry {
        val decoded = TemporaryInventoryFormat.decode(TemporaryInventoryFormat.encode(entry))

        return assertIs<DecodedEntry.Supported>(decoded).entry
    }

    private fun assertSlots(expected: List<ByteArray>, actual: List<ByteArray>) {
        assertEquals(expected.size, actual.size)

        for ((index, slot) in expected.withIndex()) {
            assertContentEquals(slot, actual[index], "slot $index")
        }
    }

    private fun readOrFail(bytes: ByteArray): Int {
        require(bytes.first() != UNREADABLE) { "Unknown item" }

        return bytes.first().toInt()
    }

    private companion object {

        const val UNREADABLE: Byte = -1

        /**
         * An entry as surf-api wrote it in format version 1: one session with four slots, the
         * second one empty, and one retained slot; every item is a gzip stream of one byte.
         */
        val VERSION_1_ENTRY = (
            "000000010000000100000000000000010000000000000002000d50726f74656374506c7567696e00" +
                "1370726f746563743a726567696f6e5f656469740000000300000004000000151f8b080000000000" +
                "020a6304001bdf05a50100000000000000000000151f8b080000000000020a630200a18e0c3c0100" +
                "0000000000151f8b080000000000020a63060037be0b4b0100000000000002090800000001000000" +
                "0000000003000000000000000400000007000000151f8b080000000000020aab07002083b8120100" +
                "0000"
            ).hexToByteArray()

        val EMPTY = ByteArray(0)

        fun bytes(vararg values: Byte): ByteArray = values

        fun session(
            slots: List<ByteArray>,
            selectedSlot: Int = 0,
            state: ByteArray = EMPTY,
        ): StoredSession {
            return StoredSession(
                id = UUID.randomUUID(),
                owner = "ProtectPlugin",
                key = "protect:region_edit",
                selectedSlot = selectedSlot,
                slots = SlotBlock.pack(slots),
                state = state,
            )
        }
    }
}
