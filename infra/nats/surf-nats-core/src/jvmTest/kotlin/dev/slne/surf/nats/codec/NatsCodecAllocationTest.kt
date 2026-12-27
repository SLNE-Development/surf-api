package dev.slne.surf.nats.codec

import com.sun.management.ThreadMXBean
import dev.slne.surf.nats.TEST_UUID
import dev.slne.surf.nats.protocol.ProtocolHeaders
import dev.slne.surf.nats.test.proto.v1.ProfileUpdated
import java.lang.management.ManagementFactory
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Bounds what [NatsCodec] allocates for one event of 46 bytes.
 *
 * `kotlinx-serialization-protobuf` 1.12.0 and 1.13.0 wrap two serial descriptors and build their
 * sets of element names for every field of every message, to find fields that collect unknown
 * fields. That takes 12 kB per decoded and 4 kB per encoded event of this test, more than five
 * times what 1.11.0 takes. A newer version has to pass this test before `kotlinx-protobuf` in
 * `gradle/libs.versions.toml` is raised to it.
 */
class NatsCodecAllocationTest {
    private val event = ProfileUpdated(TEST_UUID, nickname = "surf", previousOwner = TEST_UUID)
    private val threads = ManagementFactory.getThreadMXBean() as ThreadMXBean

    @Test
    fun `encoding an event allocates no descriptor per field`() {
        val allocated = allocatedBytesPerCall {
            NatsCodec.encode(ProfileUpdated.serializer(), event)
        }

        assertTrue(allocated < MAX_ENCODE_BYTES, "Encoding allocates $allocated bytes")
    }

    @Test
    fun `decoding an event allocates no descriptor per field`() {
        val bytes = NatsCodec.encode(ProfileUpdated.serializer(), event)

        val allocated = allocatedBytesPerCall {
            NatsCodec.decode(
                ProfileUpdated.serializer(),
                bytes,
                ProtocolHeaders.PROTOBUF_CONTENT_TYPE,
            )
        }

        assertTrue(allocated < MAX_DECODE_BYTES, "Decoding allocates $allocated bytes")
    }

    private fun allocatedBytesPerCall(call: () -> Any): Long {
        repeat(CALLS) { call() }
        val before = threads.currentThreadAllocatedBytes
        repeat(CALLS) { call() }

        return (threads.currentThreadAllocatedBytes - before) / CALLS
    }

    private companion object {
        const val CALLS = 10_000
        const val MAX_ENCODE_BYTES = 2_000
        const val MAX_DECODE_BYTES = 3_000
    }
}
