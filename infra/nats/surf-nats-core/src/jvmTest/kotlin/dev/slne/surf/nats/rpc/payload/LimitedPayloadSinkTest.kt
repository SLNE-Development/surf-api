package dev.slne.surf.nats.rpc.payload

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LimitedPayloadSinkTest {

    @Test
    fun `bytes up to the limit are kept`() {
        val sink = LimitedPayloadSink(limit = 5)

        sink.write(byteArrayOf(1, 2, 3))
        sink.write(4)
        sink.write(byteArrayOf(9, 5, 9), 1, 1)

        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5), sink.toByteArrayOrNull())
        assertEquals(5, sink.size)
    }

    @Test
    fun `bytes above the limit are counted and the collected ones dropped`() {
        val sink = LimitedPayloadSink(limit = 5)

        sink.write(byteArrayOf(1, 2, 3, 4, 5))
        sink.write(byteArrayOf(6, 7))
        sink.write(8)

        assertNull(sink.toByteArrayOrNull())
        assertEquals(8, sink.size)
    }
}
